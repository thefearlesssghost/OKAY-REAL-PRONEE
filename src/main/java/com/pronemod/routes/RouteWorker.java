package com.pronemod.routes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;

/**
 * The route planner, on its own thread ("Prone-Routes"). The main thread hands it a request (who, where from,
 * the stops, the tag, and a road-map snapshot) and carries on; the worker builds a road graph from the snapshot
 * (once per snapshot), resolves the road-only stops (outskirts, main road, a wander), and plans each leg along
 * the roads with A*. Finished routes wait in a queue that the main thread picks up at its half-second sync.
 *
 * The worker never touches the world or an entity: it only reads the snapshot, which never changes. Everything
 * it returns is checked again on the main thread before it's used (the villager may have moved on).
 */
public final class RouteWorker {
    /** One stop: a kind, and where it is if the main thread already knows (homes, the bell, a cat...). */
    public record Leg(RouteTag.Stop kind, BlockPos at) {
    }

    public record Request(UUID villager, String level, BlockPos start, BlockPos centre, RouteTag tag, List<Leg> legs,
                          Set<Long> avoid, long seed, RoadMap.Snapshot snapshot) {
    }

    /** A finished route: the points to walk through, and which of them are stops (where they linger). */
    public record Result(UUID villager, RouteTag tag, BlockPos start, List<BlockPos> points, Set<Integer> stops) {
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Prone-Routes");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final ConcurrentLinkedQueue<Result> DONE = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger QUEUED = new AtomicInteger();

    // ---- only touched on the worker thread ----
    private static Graph graph;

    private RouteWorker() {
    }

    public static int queued() {
        return QUEUED.get();
    }

    public static void submit(Request req) {
        QUEUED.incrementAndGet();
        EXEC.execute(() -> {
            try {
                Result r = plan(req);
                if (r != null) {
                    DONE.add(r);
                } else {
                    DONE.add(new Result(req.villager(), req.tag(), req.start(), List.of(), Set.of()));
                }
            } catch (Throwable e) {
                DONE.add(new Result(req.villager(), req.tag(), req.start(), List.of(), Set.of()));
            } finally {
                QUEUED.decrementAndGet();
            }
        });
    }

    /** Finished routes since last time (main thread, at the sync). */
    public static List<Result> drain() {
        List<Result> out = new ArrayList<>();
        Result r;
        while ((r = DONE.poll()) != null) {
            out.add(r);
        }
        return out;
    }

    public static void clear() {
        DONE.clear();
        EXEC.execute(() -> graph = null);
    }

    // ---- the road graph -------------------------------------------------------------------------

    /** Road columns by (x, z), their height, and how wide the road is there (main roads are wider). */
    static final class Graph {
        final String level;
        final int version;
        final Map<Long, Integer> y = new HashMap<>();
        final Map<Long, Integer> width = new HashMap<>();
        final List<Long> nodes = new ArrayList<>();

        Graph(RoadMap.Snapshot s) {
            this.level = s.level();
            this.version = s.version();
            for (RoadMap.ChunkData c : s.chunks().values()) {
                for (int packed : c.road()) {
                    BlockPos p = RoadMap.unpack(c, packed);
                    long k = col(p.getX(), p.getZ());
                    y.put(k, p.getY());
                    nodes.add(k);
                }
            }
            for (long k : nodes) {
                int x = cx(k);
                int z = cz(k);
                // road blocks in the 5x5 around it: 25 on a wide square, ~5 on a narrow path
                int n = 0;
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        if (y.containsKey(col(x + dx, z + dz))) {
                            n++;
                        }
                    }
                }
                width.put(k, n);
            }
        }

        BlockPos pos(long k) {
            return new BlockPos(cx(k), y.get(k), cz(k));
        }

        /** The road column nearest a spot (searching outward up to r blocks), or null. */
        Long nearest(BlockPos p, int r) {
            for (int d = 0; d <= r; d++) {
                Long best = null;
                double bestD = Double.MAX_VALUE;
                for (int dx = -d; dx <= d; dx++) {
                    for (int dz = -d; dz <= d; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != d) {
                            continue;
                        }
                        long k = col(p.getX() + dx, p.getZ() + dz);
                        Integer h = y.get(k);
                        if (h != null && Math.abs(h - p.getY()) <= 4) {
                            double dd = dx * dx + dz * dz;
                            if (dd < bestD) {
                                bestD = dd;
                                best = k;
                            }
                        }
                    }
                }
                if (best != null) {
                    return best;
                }
            }
            return null;
        }
    }

    static long col(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    static int cx(long k) {
        return (int) (k >> 32);
    }

    static int cz(long k) {
        return (int) k;
    }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    // ---- planning --------------------------------------------------------------------------------

    private static Result plan(Request req) {
        if (graph == null || !graph.level.equals(req.level()) || graph.version != req.snapshot().version()) {
            graph = new Graph(req.snapshot());
        }
        Graph g = graph;
        Random rand = new Random(req.seed());
        List<BlockPos> points = new ArrayList<>();
        Set<Integer> stops = new HashSet<>();
        BlockPos from = req.start();
        for (Leg leg : req.legs()) {
            BlockPos to = leg.at() != null ? leg.at() : resolve(g, leg.kind(), from, req.centre(), rand, req.tag());
            if (to == null) {
                continue;
            }
            List<BlockPos> path = req.tag().road == RouteTag.Road.NONE ? null : roadPath(g, from, to, req.tag(),
                    req.avoid());
            if (path != null) {
                points.addAll(path);
            }
            // the stop itself (off the road, if that's where it is)
            BlockPos stand = leg.at() != null ? to : to.above();
            if (points.isEmpty() || !points.get(points.size() - 1).closerThan(stand, 2.0D)) {
                points.add(stand);
            }
            stops.add(points.size() - 1);
            from = to;
        }
        return points.isEmpty() ? null : new Result(req.villager(), req.tag(), req.start(), points, stops);
    }

    /** Where a road-only stop is: a wander (a few turns along the roads), the outskirts, a main or side road. */
    private static BlockPos resolve(Graph g, RouteTag.Stop kind, BlockPos from, BlockPos centre, Random rand,
                                    RouteTag tag) {
        if (g.nodes.isEmpty()) {
            return null;
        }
        Long start = g.nearest(from, 10);
        switch (kind) {
            case WANDER -> {
                if (start == null) {
                    return null;
                }
                // follow the road: pick a direction, keep going, now and then turn at a side road
                long cur = start;
                int[] dir = DIRS[rand.nextInt(4)];
                Set<Long> seen = new HashSet<>();
                for (int step = 0; step < 18 + rand.nextInt(18); step++) {
                    seen.add(cur);
                    List<int[]> open = new ArrayList<>();
                    for (int[] d : DIRS) {
                        long n = col(cx(cur) + d[0], cz(cur) + d[1]);
                        if (g.y.containsKey(n) && !seen.contains(n)
                                && Math.abs(g.y.get(n) - g.y.get(cur)) <= 1) {
                            open.add(d);
                        }
                    }
                    if (open.isEmpty()) {
                        break;
                    }
                    int[] next = dir;
                    boolean straight = false;
                    for (int[] d : open) {
                        straight |= d == dir;
                    }
                    if (!straight || rand.nextInt(8) == 0) {
                        next = open.get(rand.nextInt(open.size()));
                    }
                    dir = next;
                    cur = col(cx(cur) + dir[0], cz(cur) + dir[1]);
                }
                return g.pos(cur);
            }
            case OUTSKIRTS -> {
                // a road spot far from the middle of the village, but within a walk
                long best = -1;
                double bestScore = -1;
                for (int i = 0; i < 60; i++) {
                    long k = g.nodes.get(rand.nextInt(g.nodes.size()));
                    BlockPos p = g.pos(k);
                    double fromHere = Math.sqrt(p.distSqr(from));
                    if (fromHere > 56) {
                        continue;
                    }
                    double score = Math.sqrt(p.distSqr(centre)) - fromHere * 0.3D + rand.nextDouble() * 4.0D;
                    if (score > bestScore) {
                        bestScore = score;
                        best = k;
                    }
                }
                return best < 0 ? null : g.pos(best);
            }
            default -> {
                // MAIN_ROAD / SIDE_ROAD / RANDOM_ROAD: a road spot 8 to 40 blocks away, of the right width
                long best = -1;
                double bestScore = -1e9;
                for (int i = 0; i < 50; i++) {
                    long k = g.nodes.get(rand.nextInt(g.nodes.size()));
                    BlockPos p = g.pos(k);
                    double d = Math.sqrt(p.distSqr(from));
                    if (d < 8 || d > 40) {
                        continue;
                    }
                    int w = g.width.get(k);
                    double score = rand.nextDouble() * 3.0D;
                    if (kind == RouteTag.Stop.MAIN_ROAD || tag.road == RouteTag.Road.MAIN) {
                        score += w * 0.4D;
                    } else if (kind == RouteTag.Stop.SIDE_ROAD || tag.road == RouteTag.Road.SIDE) {
                        score -= w * 0.4D;
                    }
                    if (score > bestScore) {
                        bestScore = score;
                        best = k;
                    }
                }
                return best < 0 ? null : g.pos(best);
            }
        }
    }

    private record Node(long key, double f) {
    }

    /**
     * A* along the road from near {@code from} to near {@code to}: steps to any of the 8 neighbouring road columns
     * (at most one block up or down), with a tag's taste for main roads or side streets as a small extra cost,
     * and blocked spots (where the villager got stuck) made very expensive. Returns sparse waypoints every few
     * blocks and at turns, standing positions (one above the road), or null if there's no road way there.
     */
    private static List<BlockPos> roadPath(Graph g, BlockPos from, BlockPos to, RouteTag tag, Set<Long> avoid) {
        Long a = g.nearest(from, 8);
        Long b = g.nearest(to, 10);
        if (a == null || b == null || a.equals(b)) {
            return null;
        }
        Map<Long, Double> cost = new HashMap<>();
        Map<Long, Long> came = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>((x, y) -> Double.compare(x.f(), y.f()));
        cost.put(a, 0.0D);
        open.add(new Node(a, h(a, b)));
        int expanded = 0;
        boolean found = false;
        while (!open.isEmpty() && expanded < 8000) {
            Node n = open.poll();
            if (n.key() == b) {
                found = true;
                break;
            }
            double base = cost.get(n.key());
            if (n.f() > base + h(n.key(), b) + 1e-6) {
                continue; // stale entry
            }
            expanded++;
            int x = cx(n.key());
            int z = cz(n.key());
            int hy = g.y.get(n.key());
            for (int[] d : DIRS) {
                long m = col(x + d[0], z + d[1]);
                Integer my = g.y.get(m);
                if (my == null || Math.abs(my - hy) > 1) {
                    continue;
                }
                double step = (d[0] != 0 && d[1] != 0) ? 1.414D : 1.0D;
                int w = g.width.get(m);
                if (tag.road == RouteTag.Road.MAIN) {
                    step += Math.max(0, 14 - w) * 0.04D;
                } else if (tag.road == RouteTag.Road.SIDE) {
                    step += Math.max(0, w - 8) * 0.05D;
                }
                if (avoid.contains(m)) {
                    step += 25.0D;
                }
                double c = base + step;
                Double old = cost.get(m);
                if (old == null || c < old) {
                    cost.put(m, c);
                    came.put(m, n.key());
                    open.add(new Node(m, c + h(m, b)));
                }
            }
        }
        if (!found) {
            return null;
        }
        List<Long> path = new ArrayList<>();
        for (Long k = b; k != null; k = came.get(k)) {
            path.add(k);
        }
        java.util.Collections.reverse(path);
        // keep a point every 6 blocks, at turns, and the end
        List<BlockPos> out = new ArrayList<>();
        int lastKept = 0;
        for (int i = 1; i < path.size(); i++) {
            boolean last = i == path.size() - 1;
            boolean turn = false;
            if (!last) {
                long p0 = path.get(i - 1);
                long p1 = path.get(i);
                long p2 = path.get(i + 1);
                turn = (cx(p1) - cx(p0)) != (cx(p2) - cx(p1)) || (cz(p1) - cz(p0)) != (cz(p2) - cz(p1));
            }
            if (last || i - lastKept >= 6 || (turn && i - lastKept >= 3)) {
                out.add(g.pos(path.get(i)).above());
                lastKept = i;
            }
        }
        return out;
    }

    private static double h(long a, long b) {
        double dx = Math.abs(cx(a) - cx(b));
        double dz = Math.abs(cz(a) - cz(b));
        return Math.max(dx, dz) + 0.414D * Math.min(dx, dz);
    }
}
