package com.pronemod.routes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * What the ground looks like around players, chunk by chunk: which surface columns are road, farmland, water or
 * flowers. Scanned on the main thread a couple of chunks per tick (only loaded chunks near players), kept for
 * five minutes, and handed to the route worker as immutable chunk records, so the worker never touches the world.
 */
public final class RoadMap {
    /** One scanned chunk. Each column is packed as x (bits 0-3), z (4-7) and y (8-...). */
    public record ChunkData(int cx, int cz, int[] road, int[] farm, int[] water, int[] flowers, long scannedAt) {
    }

    /** Everything known about one level at one moment: what the worker plans with. Never changes once made. */
    public record Snapshot(String level, int version, Map<Long, ChunkData> chunks) {
    }

    private static final long KEEP = 6000L;
    private static final Map<String, Map<Long, ChunkData>> levels = new HashMap<>();
    private static final Map<String, Integer> versions = new HashMap<>();
    private static final Map<String, Snapshot> snapshots = new HashMap<>();

    private RoadMap() {
    }

    public static long key(int cx, int cz) {
        return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
    }

    public static String id(ServerLevel level) {
        return level.dimension().location().toString();
    }

    static boolean isRoad(Block b) {
        return b == Blocks.DIRT_PATH || b == Blocks.GRAVEL || b == Blocks.COBBLESTONE
                || b == Blocks.MOSSY_COBBLESTONE || b == Blocks.COBBLED_DEEPSLATE || b == Blocks.STONE_BRICKS
                || b == Blocks.POLISHED_ANDESITE || b == Blocks.SMOOTH_STONE || b == Blocks.TERRACOTTA
                || b == Blocks.SMOOTH_SANDSTONE || b == Blocks.CUT_SANDSTONE || b == Blocks.SPRUCE_PLANKS
                || b == Blocks.OAK_PLANKS || b == Blocks.BRICKS || b == Blocks.PACKED_MUD || b == Blocks.MUD_BRICKS;
    }

    /** Scans up to {@code budget} missing or stale chunks around this level's players. */
    public static void scan(ServerLevel level, int radiusChunks, int budget) {
        if (level.players().isEmpty()) {
            return;
        }
        String id = id(level);
        Map<Long, ChunkData> chunks = levels.computeIfAbsent(id, k -> new HashMap<>());
        long now = level.getGameTime();
        int done = 0;
        boolean changed = false;
        for (ServerPlayer player : level.players()) {
            int pcx = player.getBlockX() >> 4;
            int pcz = player.getBlockZ() >> 4;
            // nearest chunks first: rings outward
            for (int r = 0; r <= radiusChunks && done < budget; r++) {
                for (int dx = -r; dx <= r && done < budget; dx++) {
                    for (int dz = -r; dz <= r && done < budget; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        int cx = pcx + dx;
                        int cz = pcz + dz;
                        long k = key(cx, cz);
                        ChunkData old = chunks.get(k);
                        if ((old != null && now - old.scannedAt() < KEEP) || !level.getChunkSource().hasChunk(cx, cz)) {
                            continue;
                        }
                        chunks.put(k, scanChunk(level, cx, cz, now));
                        done++;
                        changed = true;
                    }
                }
            }
        }
        // forget chunks far from everyone
        if (chunks.size() > 600) {
            chunks.values().removeIf(c -> now - c.scannedAt() > KEEP * 2);
            changed = true;
        }
        if (changed) {
            versions.merge(id, 1, Integer::sum);
        }
    }

    private static ChunkData scanChunk(ServerLevel level, int cx, int cz, long now) {
        List<Integer> road = new ArrayList<>();
        List<Integer> farm = new ArrayList<>();
        List<Integer> water = new ArrayList<>();
        List<Integer> flowers = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int wx = (cx << 4) + x;
                int wz = (cz << 4) + z;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
                pos.set(wx, y, wz);
                BlockState state = level.getBlockState(pos);
                int packed = x | (z << 4) | ((y + 2048) << 8);
                if (state.getFluidState().is(FluidTags.WATER)) {
                    water.add(packed);
                } else if (state.is(Blocks.FARMLAND)) {
                    farm.add(packed);
                } else if (isRoad(state.getBlock())) {
                    road.add(packed);
                } else if (level.getBlockState(pos.move(0, 1, 0)).is(BlockTags.FLOWERS)) {
                    flowers.add(packed);
                }
            }
        }
        return new ChunkData(cx, cz, toArray(road), toArray(farm), toArray(water), toArray(flowers), now);
    }

    private static int[] toArray(List<Integer> list) {
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    public static BlockPos unpack(ChunkData c, int packed) {
        return new BlockPos((c.cx() << 4) + (packed & 15), (packed >> 8) - 2048, (c.cz() << 4) + ((packed >> 4) & 15));
    }

    /** The current snapshot for a level (a new one only after something was scanned), or null if nothing yet. */
    public static Snapshot snapshot(ServerLevel level) {
        String id = id(level);
        Map<Long, ChunkData> chunks = levels.get(id);
        if (chunks == null || chunks.isEmpty()) {
            return null;
        }
        int version = versions.getOrDefault(id, 0);
        Snapshot s = snapshots.get(id);
        if (s == null || s.version() != version) {
            s = new Snapshot(id, version, Map.copyOf(chunks));
            snapshots.put(id, s);
        }
        return s;
    }

    /** A random column of some kind (farm, water, flowers) within reach of a spot, or null. */
    public static BlockPos pick(ServerLevel level, BlockPos near, int radius, char kind, java.util.Random rand) {
        Map<Long, ChunkData> chunks = levels.get(id(level));
        if (chunks == null) {
            return null;
        }
        int r = (radius >> 4) + 1;
        List<BlockPos> found = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                ChunkData c = chunks.get(key((near.getX() >> 4) + dx, (near.getZ() >> 4) + dz));
                if (c == null) {
                    continue;
                }
                int[] arr = kind == 'f' ? c.farm() : kind == 'w' ? c.water() : c.flowers();
                // a few samples per chunk is plenty
                for (int i = 0; i < Math.min(arr.length, 6); i++) {
                    BlockPos p = unpack(c, arr[rand.nextInt(arr.length)]);
                    if (p.distSqr(near) <= (double) radius * radius) {
                        found.add(p);
                    }
                }
            }
        }
        return found.isEmpty() ? null : found.get(rand.nextInt(found.size()));
    }

    public static void clear() {
        levels.clear();
        versions.clear();
        snapshots.clear();
    }
}
