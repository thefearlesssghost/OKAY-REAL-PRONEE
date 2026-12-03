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
 * (percent chance per check, 0 = vanilla). Never goes past one villager per bed, or 48 villagers in an area.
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
                grow(level, player);
            }
        }
    }

    private static void grow(ServerLevel level, ServerPlayer player) {
        List<Villager> villagers = level.getEntitiesOfClass(Villager.class,
                player.getBoundingBox().inflate(RANGE, 24.0D, RANGE), v -> v.isAlive() && !(v instanceof ShadyVillager));
        if (villagers.size() < 2 || villagers.size() >= AREA_CAP) {
            return; // not a village (or already crowded)
        }
        long beds = level.getPoiManager().getCountInRange(h -> h.is(PoiTypes.HOME), player.blockPosition(), RANGE,
                PoiManager.Occupancy.ANY);
        if (villagers.size() >= beds) {
            return;
        }
        // Arrive next to an existing villager, so it's always inside the village.
        Villager anchor = villagers.get(RAND.nextInt(villagers.size()));
        for (int attempt = 0; attempt < 8; attempt++) {
            BlockPos pos = anchor.blockPosition().offset(RAND.nextInt(7) - 3, 0, RAND.nextInt(7) - 3);
            if (pos.distSqr(player.blockPosition()) < 100.0D || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())
                    || level.isEmptyBlock(pos.below())) {
                continue;
            }
            Villager baby = EntityType.VILLAGER.create(level);
            if (baby == null) {
                return;
            }
            baby.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, RAND.nextFloat() * 360.0F, 0.0F);
            baby.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.BREEDING, null);
            if (RAND.nextInt(4) == 0) {
                baby.setAge(-24000);
            }
            level.addFreshEntity(baby);
            return;
        }
    }
}
