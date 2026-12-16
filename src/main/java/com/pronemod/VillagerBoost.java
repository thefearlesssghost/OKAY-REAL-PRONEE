package com.pronemod;

import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.Villager;

/**
 * More villagers: villages are bigger now (see the worldgen overrides), so a village that has beds nobody sleeps
 * in slowly fills them with new arrivals, whether or not anyone breeds. Rate is the "Villager Spawn Rate" setting
 * (percent chance per check, 0 = vanilla). Only fills unclaimed beds, never past one villager per bed or 48 in an area.
 */
public final class VillagerBoost {
    private static final Random RAND = new Random();
    private static final int CHECK_TICKS = 200;
    private static final int RANGE = 48;
    private static final int AREA_CAP = 48;

    private VillagerBoost() {
    }

    public static void tick(MinecraftServer server) {
        int rate = ProneConfig.get().villagerSpawnRate;
        if (rate <= 0 || server.getTickCount() % CHECK_TICKS != 0) {
            return;
        }
        ServerLevel level = server.overworld();
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator() && RAND.nextInt(100) < rate) {
                grow(level, player.blockPosition(), player.blockPosition());
            }
        }
    }

    /**
     * One check around a spot: if it's a village with unclaimed beds, a newcomer turns up beside a villager (not
     * within 10 blocks of {@code avoid}, so nobody sees them pop in). Beds villagers have already claimed don't
     * count, so iron farms and trading halls (every bed taken, or few beds) are left alone, and it never competes
     * with a village that's already full. Returns the newcomer, or null.
     */
    public static Villager grow(ServerLevel level, BlockPos center, BlockPos avoid) {
        List<Villager> villagers = level.getEntitiesOfClass(Villager.class,
                new net.minecraft.world.phys.AABB(center).inflate(RANGE, 24.0D, RANGE),
                v -> v.isAlive() && !(v instanceof ShadyVillager));
        if (villagers.size() < 2 || villagers.size() >= AREA_CAP) {
            return null; // not a village (or already crowded)
        }
        PoiManager poi = level.getPoiManager();
        long beds = poi.getCountInRange(h -> h.is(PoiTypes.HOME), center, RANGE, PoiManager.Occupancy.ANY);
        long free = poi.getCountInRange(h -> h.is(PoiTypes.HOME), center, RANGE, PoiManager.Occupancy.HAS_SPACE);
        long babies = villagers.stream().filter(Villager::isBaby).count();
        // Each baby is already on its way to a bed of its own.
        if (villagers.size() >= beds || free - babies <= 0) {
            return null;
        }
        // Arrive next to an existing villager, so it's always inside the village.
        Villager anchor = villagers.get(RAND.nextInt(villagers.size()));
        for (int attempt = 0; attempt < 8; attempt++) {
            BlockPos pos = anchor.blockPosition().offset(RAND.nextInt(7) - 3, 0, RAND.nextInt(7) - 3);
            if ((avoid != null && pos.distSqr(avoid) < 100.0D) || !level.isEmptyBlock(pos)
                    || !level.isEmptyBlock(pos.above()) || level.isEmptyBlock(pos.below())) {
                continue;
            }
            Villager newcomer = EntityType.VILLAGER.create(level);
            if (newcomer == null) {
                return null;
            }
            newcomer.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, RAND.nextFloat() * 360.0F, 0.0F);
            newcomer.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.BREEDING, null);
            if (RAND.nextInt(4) == 0) {
                newcomer.setAge(-24000);
            }
            level.addFreshEntity(newcomer);
            return newcomer;
        }
        return null;
    }
}
