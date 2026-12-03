package com.pronemod.routes;

import com.pronemod.GroupRule;
import com.pronemod.ProneConfig;
import com.pronemod.ProneMod;
import com.pronemod.ShadyVillager;
import com.pronemod.VillagerChat;
import com.pronemod.VillagerGroups;
import com.pronemod.VillagerMemory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.phys.Vec3;

/**
 * Villagers walking their routes. Main thread only: this decides who sets off and where, hands the planning to
 * {@link RouteWorker}, and every half second (the sync) picks up finished plans, checks they still make sense,
 * and steers each walker to its next waypoint. Routes change as things happen:
 *
 *  - rain: a villager who minds the rain turns for home (a Rain Dodger hurries)
 *  - danger: a monster nearby and they drop the walk and head for home or the bell, quickly
 *  - stuck: blocked for a few seconds (you fenced the road?) and they skip that bit, grumbling, and the next
 *    plan avoids the spot
 *  - you: curious walkers wander over to see what you're holding, then carry on; talk to a walker and it stops,
 *    then picks its route up again afterwards
 *  - the village routine: if the villager's brain sends it to work or bed, it lets the walk go (except the
 *    stubborn evening walkers, who finish theirs first)
 *  - company: some walks bring a neighbour along, who follows the leader (and so they're a group, and talk)
 *
 * Also here: the relaxed pace. Villagers walk at {@link ProneConfig#walkPace}% speed unless they're in a hurry
 * (panicking, running from you or a monster).
 */
public final class VillagerRoutes {
    private static final Random RAND = new Random();
    private static final ResourceLocation PACE = ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "relaxed_pace");
    /** At most this many walks at once, and plans waiting on the worker. */
    private static final int MAX_WALKS = 28;
    private static final int MAX_QUEUED = 8;
    /** Longest a walk can last (ticks), and a work-time break. */
    private static final long MAX_WALK = 4800L;
    private static final long MAX_BREAK = 1600L;

    /** One villager walking a route. */
    private static final class Walk {
        final Villager v;
        final RouteTag tag;
        List<BlockPos> points;
        Set<Integer> stops;
        int idx;
        long startedAt;
        long lingerUntil;
        long pausedUntil;
        Vec3 target;
        double best = Double.MAX_VALUE;
        int still;
        int stuck;
        int yields;
        boolean rainHandled;
        boolean fleeing;
        boolean curiousDone;
        boolean onBreak;
        /** Walking with someone: follows this villager instead of its own points. */
        Villager leader;

        Walk(Villager v, RouteTag tag, List<BlockPos> points, Set<Integer> stops, long now) {
            this.v = v;
            this.tag = tag;
            this.points = new ArrayList<>(points);
            this.stops = new HashSet<>(stops);
            this.startedAt = now;
        }
    }

    private record Planned(Villager v, long at, Villager companion, boolean onBreak, boolean rainHandled) {
    }

    private static final Map<UUID, Walk> walks = new HashMap<>();
    private static final Map<UUID, Planned> planning = new HashMap<>();
    /** When each villager may set off again. */
    private static final Map<UUID, Long> restUntil = new HashMap<>();
    /** Villagers in a hurry until then (no relaxed pace). */
    private static final Map<UUID, Long> hurryUntil = new HashMap<>();
    /** Spots a villager got stuck at lately, to route around (road columns). */
    private static final Map<UUID, Set<Long>> avoid = new HashMap<>();

    private VillagerRoutes() {
    }

    // ---- outside hooks ------------------------------------------------------------------------------

    /** The route tag a villager is walking right now, or null. */
    public static RouteTag walking(Villager v) {
        Walk w = walks.get(v.getUUID());
        return w == null ? null : w.tag;
    }

    /** The three tags this villager walks by. */
    public static RouteTag[] tagsOf(Villager v) {
        return RouteTag.forVillager(v.getUUID(), VillagerChat.job(v), VillagerMemory.personality(v));
    }

    /**
     * You started talking to a walker: it stops (the route waits) and returns true. False if it wasn't walking
     * a route.
     */
    public static boolean pause(Villager v, long now) {
        Walk w = walks.get(v.getUUID());
        if (w == null) {
            return false;
        }
        w.pausedUntil = now + 120L;
        w.target = null;
        return true;
    }

    /** No relaxed pace for a while: it's running from something. */
    public static void hurry(Villager v, long ticks) {
        hurryUntil.put(v.getUUID(), v.level().getGameTime() + ticks);
        AttributeInstance speed = v.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(PACE);
        }
    }

    public static void clear() {
        walks.clear();
        planning.clear();
        restUntil.clear();
        hurryUntil.clear();
        avoid.clear();
        RoadMap.clear();
        RouteWorker.clear();
    }

    // ---- the tick -------------------------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        ProneConfig cfg = ProneConfig.get();
        int t = server.getTickCount();
        if (cfg.routes && t % 4 == 1) {
            for (ServerLevel level : server.getAllLevels()) {
                RoadMap.scan(level, cfg.activeRange / 16 + 1, cfg.budget(2));
            }
        }
        if (t % 10 == 0) {
            sync(server);
        }
        if (cfg.routes && t % cfg.every(40) == 20) {
            for (ServerLevel level : server.getAllLevels()) {
                start(level);
            }
        }
        if (t % cfg.every(20) == 15) {
            pace(server);
        }
        if (t % 1200 == 0) {
            long now = server.overworld().getGameTime();
            restUntil.values().removeIf(at -> at < now);
            hurryUntil.values().removeIf(at -> at < now);
            if (avoid.size() > 200) {
                avoid.clear();
            }
        }
    }

    // ---- the half-second sync -------------------------------------------------------------------------

    private static void sync(MinecraftServer server) {
        // 1. Plans the worker finished: check them against how things are now before using them.
        for (RouteWorker.Result r : RouteWorker.drain()) {
            Planned p = planning.remove(r.villager());
            if (p == null) {
                continue;
            }
            Villager v = p.v();
            long now = v.level().getGameTime();
            boolean fresh = !r.points().isEmpty() && usable(v) && v.blockPosition().distSqr(r.start()) <= 8 * 8
                    && free(v, r.tag(), now) && !walks.containsKey(v.getUUID());
            if (!fresh) {
                rest(v, now, 200);
                continue;
            }
            Walk w = new Walk(v, r.tag(), r.points(), r.stops(), now);
            w.onBreak = p.onBreak();
            w.rainHandled = p.rainHandled(); // a walk home out of the rain doesn't turn for home again
            walks.put(v.getUUID(), w);
            if (RAND.nextInt(100) < 30) {
                VillagerChat.murmur(v, null, "route_start", Map.of("route", r.tag().id()), 6);
            }
            Villager c = p.companion();
            if (c != null && usable(c) && !walks.containsKey(c.getUUID()) && free(c, r.tag(), now)
                    && c.distanceToSqr(v) < 10 * 10) {
                Walk cw = new Walk(c, r.tag(), List.of(), Set.of(), now);
                cw.leader = v;
                walks.put(c.getUUID(), cw);
            }
        }
        // forget plans the worker never answered
        planning.values().removeIf(p -> p.v().level().getGameTime() - p.at() > 400L || !p.v().isAlive());

        // 2. Everyone walking: one step of steering each.
        Iterator<Walk> it = walks.values().iterator();
        List<Walk> ended = new ArrayList<>();
        while (it.hasNext()) {
            Walk w = it.next();
            if (!step(w)) {
                ended.add(w);
            }
        }
        for (Walk w : ended) {
            end(w);
        }
    }

    /** Steers one walker. False when the walk is over. */
    private static boolean step(Walk w) {
        Villager v = w.v;
        if (!usable(v)) {
            return false;
        }
        ServerLevel level = (ServerLevel) v.level();
        long now = level.getGameTime();
        // Talking or hanging out: the route waits (and gives them a moment after)
        if (VillagerChat.talkingTo(v) || VillagerGroups.isHanging(v)) {
            w.pausedUntil = now + 100L;
            w.target = null;
            return true;
        }
        if (now < w.pausedUntil) {
            return true;
        }
        if (now - w.startedAt > (w.onBreak ? MAX_BREAK : MAX_WALK)) {
            return false;
        }

        // Walking with someone: keep up with them, a step behind
        if (w.leader != null) {
            Walk lw = walks.get(w.leader.getUUID());
            if (lw == null || !usable(w.leader)) {
                return false;
            }
            if (v.distanceToSqr(w.leader) > 2.5D * 2.5D && !v.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)) {
                v.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                        new WalkTarget(new EntityTracker(w.leader, false), lw.tag.pace + 0.04F, 2));
            }
            return true;
        }

        if (!w.fleeing && !free(v, w.tag, now)) {
            return false;
        }

        // Danger: drop the walk, head somewhere safe, quickly
        if (!w.fleeing && !level.getEntitiesOfClass(LivingEntity.class, v.getBoundingBox().inflate(10.0D),
                e -> e instanceof Enemy && e.isAlive()).isEmpty()) {
            BlockPos safe = memoryPos(v, MemoryModuleType.HOME);
            if (safe == null) {
                safe = memoryPos(v, MemoryModuleType.MEETING_POINT);
            }
            if (safe == null) {
                return false;
            }
            w.fleeing = true;
            w.points = new ArrayList<>(List.of(safe));
            w.stops = new HashSet<>(Set.of(0));
            w.idx = 0;
            w.target = null;
            hurry(v, 300L);
            VillagerChat.murmur(v, null, "route_danger", Map.of(), 2);
        }

        // Rain: those who mind it head home
        if (!w.rainHandled && (w.tag.rain == RouteTag.Rain.AVOID || w.tag.rain == RouteTag.Rain.FLEE)
                && level.isRainingAt(v.blockPosition().above())) {
            w.rainHandled = true;
            BlockPos home = memoryPos(v, MemoryModuleType.HOME);
            if (home != null) {
                replan(w, List.of(new RouteWorker.Leg(RouteTag.Stop.HOME, home)), now);
                if (w.tag.rain == RouteTag.Rain.FLEE) {
                    hurry(v, 400L);
                }
                VillagerChat.murmur(v, null, "route_rain", Map.of(), 2);
                return true;
            }
            return false;
        }

        // Curious: wander over to a player to see what they've got, once per walk
        if (w.tag.curious && !w.curiousDone && RAND.nextInt(100) < 25) {
            ServerPlayer p = level.getNearestPlayer(v, 10.0D) instanceof ServerPlayer sp ? sp : null;
            if (p != null && !p.isSpectator() && v.hasLineOfSight(p) && !VillagerChat.busyWith(p)) {
                w.curiousDone = true;
                Vec3 toward = v.position().subtract(p.position()).normalize().scale(2.2D).add(p.position());
                Set<Integer> before = new HashSet<>(w.stops);
                w.points.add(w.idx, BlockPos.containing(toward));
                Set<Integer> moved = new HashSet<>();
                for (int st : before) {
                    moved.add(st >= w.idx ? st + 1 : st);
                }
                moved.add(w.idx);
                w.stops = moved;
                w.target = null;
                VillagerChat.murmurTo(v, p, "route_curious", Map.of("route", w.tag.id()), 30);
            }
        }

        // Standing about at a stop
        if (now < w.lingerUntil) {
            return true;
        }

        if (w.idx >= w.points.size()) {
            return false;
        }
        BlockPos p = w.points.get(w.idx);
        Vec3 want = Vec3.atBottomCenterOf(p);
        boolean stop = w.stops.contains(w.idx);
        double reach = stop ? 1.9D : 2.6D;
        if (v.position().distanceToSqr(want) < reach * reach) {
            w.idx++;
            w.best = Double.MAX_VALUE;
            w.still = 0;
            if (stop) {
                w.lingerUntil = now + (long) (w.tag.linger * (0.6D + RAND.nextDouble() * 0.8D));
                if (w.fleeing) {
                    return false;
                }
                eraseOurs(w);
                return w.idx < w.points.size();
            }
            if (w.idx >= w.points.size()) {
                return false;
            }
            p = w.points.get(w.idx);
            want = Vec3.atBottomCenterOf(p);
        }

        // Make sure the brain is walking to our point (without fighting the village routine)
        Optional<WalkTarget> cur = v.getBrain().getMemory(MemoryModuleType.WALK_TARGET);
        if (cur.isPresent()) {
            Vec3 at = cur.get().getTarget().currentPosition();
            boolean ours = at.distanceToSqr(want) < 1.5D || (w.target != null && at.distanceToSqr(w.target) < 1.5D);
            if (!ours) {
                w.yields++;
                if (!w.tag.stubborn && !w.fleeing) {
                    return w.yields <= 6;
                }
            }
        }
        if (w.target == null || w.target.distanceToSqr(want) > 0.01D || cur.isEmpty()) {
            v.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(want, w.fleeing ? 0.6F : w.tag.pace, 1));
            if (w.target == null || w.target.distanceToSqr(want) > 0.01D) {
                w.best = Double.MAX_VALUE;
                w.still = 0;
            }
            w.target = want;
        }

        // Stuck? Skip this bit, grumble, and remember to avoid it
        double d = v.position().distanceTo(want);
        if (d < w.best - 0.3D) {
            w.best = d;
            w.still = 0;
        } else if (++w.still >= 8) {
            w.still = 0;
            w.best = Double.MAX_VALUE;
            if (++w.stuck > 2) {
                return false;
            }
            avoid.computeIfAbsent(v.getUUID(), k -> new HashSet<>()).add(RouteWorker.col(p.getX(), p.getZ()));
            w.idx++;
            w.target = null;
            if (RAND.nextInt(100) < 60) {
                VillagerChat.murmur(v, null, "route_blocked", Map.of("route", w.tag.id()), 2);
            }
            return w.idx < w.points.size();
        }
        return true;
    }

    private static void eraseOurs(Walk w) {
        Optional<WalkTarget> cur = w.v.getBrain().getMemory(MemoryModuleType.WALK_TARGET);
        if (cur.isPresent() && w.target != null && cur.get().getTarget().currentPosition().distanceToSqr(w.target) < 1.5D) {
            w.v.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            w.v.getNavigation().stop();
        }
        w.target = null;
    }

    private static void end(Walk w) {
        walks.remove(w.v.getUUID());
        if (w.v.isAlive()) {
            eraseOurs(w);
            rest(w.v, w.v.level().getGameTime(), 600 + RAND.nextInt(1800));
        }
    }

    private static void rest(Villager v, long now, int ticks) {
        restUntil.put(v.getUUID(), now + ticks);
    }

    /** Asks the worker for a new plan from where the walker is now (it keeps walking its old one meanwhile). */
    private static void replan(Walk w, List<RouteWorker.Leg> legs, long now) {
        ServerLevel level = (ServerLevel) w.v.level();
        RoadMap.Snapshot snap = RoadMap.snapshot(level);
        if (snap == null || planning.containsKey(w.v.getUUID())) {
            return;
        }
        walks.remove(w.v.getUUID());
        eraseOurs(w);
        planning.put(w.v.getUUID(), new Planned(w.v, now, null, w.onBreak, true));
        RouteWorker.submit(new RouteWorker.Request(w.v.getUUID(), snap.level(), w.v.blockPosition(),
                centre(w.v), w.tag, legs, Set.copyOf(avoid.getOrDefault(w.v.getUUID(), Set.of())), RAND.nextLong(), snap));
    }

    // ---- setting off --------------------------------------------------------------------------------

    private static void start(ServerLevel level) {
        if (level.players().isEmpty() || walks.size() >= MAX_WALKS || RouteWorker.queued() >= MAX_QUEUED) {
            return;
        }
        RoadMap.Snapshot snap = RoadMap.snapshot(level);
        if (snap == null) {
            return;
        }
        long now = level.getGameTime();
        int period = RouteTag.T.now(level.getDayTime());
        if (period == 0) {
            return;
        }
        boolean raining = level.isRaining();
        List<Villager> pool = new ArrayList<>(VillagerGroups.nearPlayers(level));
        java.util.Collections.shuffle(pool, RAND);
        int budget = ProneConfig.get().budget(3);
        for (Villager v : pool) {
            if (budget <= 0 || walks.size() >= MAX_WALKS) {
                break;
            }
            UUID id = v.getUUID();
            if (v.isBaby() || walks.containsKey(id) || planning.containsKey(id) || restUntil.getOrDefault(id, 0L) > now
                    || RAND.nextInt(100) >= 14) {
                continue;
            }
            boolean working = v.getBrain().isActive(Activity.WORK) && !idleJob(v);
            List<RouteTag> fit = new ArrayList<>();
            for (RouteTag tag : tagsOf(v)) {
                if (tag.fits(period, raining) && free(v, tag, now) && (!working || tag.breakOk)) {
                    fit.add(tag);
                }
            }
            if (fit.isEmpty() || (working && RAND.nextInt(100) >= 30)) {
                rest(v, now, 400);
                continue;
            }
            RouteTag tag = fit.get(RAND.nextInt(fit.size()));
            List<RouteWorker.Leg> legs = new ArrayList<>();
            for (RouteTag.Stop stop : tag.stops) {
                if (stop.onRoads()) {
                    legs.add(new RouteWorker.Leg(stop, null));
                } else {
                    BlockPos at = place(level, v, stop);
                    if (at != null) {
                        legs.add(new RouteWorker.Leg(stop, at));
                    }
                }
            }
            if (legs.isEmpty()) {
                rest(v, now, 600);
                continue;
            }
            Villager companion = null;
            if (RAND.nextFloat() < tag.social) {
                companion = friend(level, v, now, tag);
            }
            planning.put(id, new Planned(v, now, companion, working, false));
            RouteWorker.submit(new RouteWorker.Request(id, snap.level(), v.blockPosition(), centre(v), tag, legs,
                    Set.copyOf(avoid.getOrDefault(id, Set.of())), RAND.nextLong(), snap));
            budget--;
        }
    }

    /** A nearby free villager to bring along. */
    private static Villager friend(ServerLevel level, Villager v, long now, RouteTag tag) {
        Villager best = null;
        double bestD = 7.0D * 7.0D;
        for (Villager o : level.getEntitiesOfClass(Villager.class, v.getBoundingBox().inflate(7.0D), VillagerRoutes::usable)) {
            if (o == v || o.isBaby() || walks.containsKey(o.getUUID()) || planning.containsKey(o.getUUID())
                    || !free(o, tag, now)) {
                continue;
            }
            double d = o.distanceToSqr(v);
            if (d < bestD) {
                bestD = d;
                best = o;
            }
        }
        return best;
    }

    /** Where a world stop is for this villager, or null if it has none. */
    private static BlockPos place(ServerLevel level, Villager v, RouteTag.Stop stop) {
        BlockPos here = v.blockPosition();
        PoiManager poi = level.getPoiManager();
        switch (stop) {
            case HOME:
                return memoryPos(v, MemoryModuleType.HOME);
            case WORK:
                return memoryPos(v, MemoryModuleType.JOB_SITE);
            case BELL: {
                BlockPos bell = memoryPos(v, MemoryModuleType.MEETING_POINT);
                return bell != null ? bell : poi.findClosest(h -> h.is(PoiTypes.MEETING), here, 64,
                        PoiManager.Occupancy.ANY).orElse(null);
            }
            case WORKSHOP: {
                BlockPos own = memoryPos(v, MemoryModuleType.JOB_SITE);
                List<BlockPos> sites = poi.getInRange(h -> h.is(PoiTypeTags.ACQUIRABLE_JOB_SITE), here, 40,
                        PoiManager.Occupancy.ANY).map(PoiRecord::getPos).filter(b -> !b.equals(own)).limit(24).toList();
                return sites.isEmpty() ? null : sites.get(RAND.nextInt(sites.size()));
            }
            case NEIGHBOR_HOME: {
                BlockPos own = memoryPos(v, MemoryModuleType.HOME);
                List<BlockPos> homes = poi.getInRange(h -> h.is(PoiTypes.HOME), here, 48, PoiManager.Occupancy.ANY)
                        .map(PoiRecord::getPos).filter(b -> !b.equals(own) && b.distSqr(here) > 64).limit(24).toList();
                return homes.isEmpty() ? null : homes.get(RAND.nextInt(homes.size()));
            }
            case FARM: {
                BlockPos f = RoadMap.pick(level, here, 40, 'f', RAND);
                return f == null ? null : f.above();
            }
            case FLOWERS: {
                BlockPos f = RoadMap.pick(level, here, 40, 'o', RAND);
                return f == null ? null : f.above();
            }
            case WATER: {
                BlockPos w = RoadMap.pick(level, here, 48, 'w', RAND);
                return w == null ? null : shore(level, w);
            }
            case GOLEM: {
                List<IronGolem> golems = level.getEntitiesOfClass(IronGolem.class, v.getBoundingBox().inflate(40.0D),
                        Entity::isAlive);
                return golems.isEmpty() ? null : golems.get(RAND.nextInt(golems.size())).blockPosition();
            }
            case CAT: {
                List<Cat> cats = level.getEntitiesOfClass(Cat.class, v.getBoundingBox().inflate(32.0D), Entity::isAlive);
                return cats.isEmpty() ? null : cats.get(RAND.nextInt(cats.size())).blockPosition();
            }
            default:
                return null;
        }
    }

    /** A dry spot to stand beside some water (one or two blocks from it), or null. */
    private static BlockPos shore(ServerLevel level, BlockPos water) {
        for (int r = 1; r <= 2; r++) {
            for (int[] d : new int[][] {{r, 0}, {-r, 0}, {0, r}, {0, -r}}) {
                BlockPos ground = water.offset(d[0], 0, d[1]);
                for (int dy = 1; dy >= -1; dy--) {
                    BlockPos g = ground.above(dy);
                    if (level.getBlockState(g).isSolid() && level.getBlockState(g.above()).isAir()
                            && level.getBlockState(g.above(2)).isAir()) {
                        return g.above();
                    }
                }
            }
        }
        return null;
    }

    private static BlockPos memoryPos(Villager v, MemoryModuleType<GlobalPos> type) {
        Optional<GlobalPos> g = v.getBrain().getMemory(type);
        if (g.isEmpty() || g.get().dimension() != v.level().dimension()) {
            return null;
        }
        return g.get().pos();
    }

    /** The middle of the village, as this villager knows it (its bell), or where it stands. */
    private static BlockPos centre(Villager v) {
        BlockPos bell = memoryPos(v, MemoryModuleType.MEETING_POINT);
        return bell != null ? bell : v.blockPosition();
    }

    // ---- who's free to walk -----------------------------------------------------------------------

    private static boolean usable(Villager v) {
        return v != null && v.isAlive() && !v.isRemoved() && !(v instanceof ShadyVillager) && !v.isSleeping();
    }

    /** Unemployed villagers and nitwits have nothing to do at work time, so it counts as free time. */
    private static boolean idleJob(Villager v) {
        String job = VillagerChat.job(v);
        return job.equals("none") || job.equals("nitwit");
    }

    /**
     * Whether the village routine leaves this villager free for a walk of this kind: free time and meeting time
     * always; work time for a break (or if it has no job); bed time only for the stubborn evening walkers, and
     * only early in the night.
     */
    private static boolean free(Villager v, RouteTag tag, long now) {
        if (!usable(v) || v.isBaby() || v.getTradingPlayer() != null || VillagerChat.talkingTo(v)
                || com.pronemod.events.RandomEvents.tagged(v)
                || VillagerGroups.isHanging(v) || v.getBrain().isActive(Activity.PANIC)) {
            return false;
        }
        var brain = v.getBrain();
        if (brain.isActive(Activity.IDLE) || brain.isActive(Activity.MEET) || brain.isActive(Activity.PLAY)) {
            return true;
        }
        if (brain.isActive(Activity.WORK)) {
            return idleJob(v) || tag == null || tag.breakOk;
        }
        if (brain.isActive(Activity.REST)) {
            long t = Math.floorMod(v.level().getDayTime(), 24000L);
            return tag != null && tag.stubborn && t < 14000L;
        }
        return false;
    }

    // ---- the relaxed pace -----------------------------------------------------------------------------

    /** Everyone near a player walks at the relaxed pace, unless in a hurry. */
    private static void pace(MinecraftServer server) {
        int pace = ProneConfig.get().walkPace;
        for (ServerLevel level : server.getAllLevels()) {
            long now = level.getGameTime();
            for (Villager v : VillagerGroups.nearPlayers(level)) {
                AttributeInstance speed = v.getAttribute(Attributes.MOVEMENT_SPEED);
                if (speed == null) {
                    continue;
                }
                boolean hurrying = pace >= 100 || v.getBrain().isActive(Activity.PANIC) || v.getBrain().isActive(Activity.RAID)
                        || hurryUntil.getOrDefault(v.getUUID(), 0L) > now;
                if (hurrying) {
                    speed.removeModifier(PACE);
                } else {
                    AttributeModifier m = speed.getModifier(PACE);
                    double amount = pace / 100.0D - 1.0D;
                    if (m == null || Math.abs(m.amount() - amount) > 1e-4) {
                        speed.addOrUpdateTransientModifier(new AttributeModifier(PACE, amount,
                                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
                    }
                }
            }
        }
    }
}
