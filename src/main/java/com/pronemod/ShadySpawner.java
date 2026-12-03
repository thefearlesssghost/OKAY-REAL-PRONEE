package com.pronemod;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Makes the Shady Villager turn up: every village gets one roll a day (90%) the first time a player comes near it,
 * and he waits just outside it. Never more than one per village. /shady summons one for testing.
 */
public final class ShadySpawner {
    private static final Random RAND = new Random();
    /** How often (ticks) to look for villages near players. */
    private static final int CHECK_TICKS = 100;
    /** Chance a village gets a dealer on a given day. */
    private static final double CHANCE = 0.90D;
    /** Villages already rolled today: key = village cell, value = the day it was rolled. */
    private static final Map<Long, Long> rolled = new HashMap<>();

    private ShadySpawner() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("shady").requires(src -> src.hasPermission(2))
                        .executes(ctx -> summon(ctx.getSource().getPlayerOrException(), 0))
                        .then(Commands.argument("shadiness", IntegerArgumentType.integer(1, 5))
                                .executes(ctx -> summon(ctx.getSource().getPlayerOrException(),
                                        IntegerArgumentType.getInteger(ctx, "shadiness"))))));
    }

    private static int summon(ServerPlayer player, int shadiness) {
        ServerLevel level = (ServerLevel) player.level();
        Vec3 look = player.getLookAngle();
        BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                BlockPos.containing(player.getX() + look.x * 8.0D, 0, player.getZ() + look.z * 8.0D));
        ShadyVillager shady = spawnAt(level, pos, shadiness);
        player.sendSystemMessage(Component.literal(shady == null ? "No room for a shady villager there."
                : "A shady villager (level " + shady.shadiness + ") steps out of the dark."));
        return shady == null ? 0 : 1;
    }

    static ShadyVillager spawnAt(ServerLevel level, BlockPos pos, int shadiness) {
        ShadyVillager shady = ProneMod.SHADY.create(level);
        if (shady == null) {
            return null;
        }
        shady.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, RAND.nextFloat() * 360.0F, 0.0F);
        shady.setup(shadiness > 0 ? shadiness : ShadyDeals.rollShadiness(RAND));
        shady.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.EVENT, null);
        if (!level.addFreshEntity(shady)) {
            return null;
        }
        level.sendParticles(ParticleTypes.SMOKE, shady.getX(), shady.getY() + 1.0D, shady.getZ(), 14, 0.3D, 0.5D,
                0.3D, 0.02D);
        return shady;
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % CHECK_TICKS != 0) {
            return;
        }
        ServerLevel level = server.overworld();
        long day = level.getDayTime() / 24000L;
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()) {
                checkVillage(level, player, day);
            }
        }
    }

    /** If the player is near a village (three or more villagers) that hasn't rolled today, roll for it. */
    private static void checkVillage(ServerLevel level, ServerPlayer player, long day) {
        List<Villager> villagers = level.getEntitiesOfClass(Villager.class,
                player.getBoundingBox().inflate(48.0D, 24.0D, 48.0D), v -> v.isAlive() && !(v instanceof ShadyVillager));
        if (villagers.size() < 3) {
            return;
        }
        double cx = 0;
        double cz = 0;
        for (Villager v : villagers) {
            cx += v.getX();
            cz += v.getZ();
        }
        cx /= villagers.size();
        cz /= villagers.size();
        double radius = 0;
        for (Villager v : villagers) {
            radius = Math.max(radius, Math.hypot(v.getX() - cx, v.getZ() - cz));
        }
        long key = (((long) Math.floor(cx / 96.0D)) << 32) ^ (((long) Math.floor(cz / 96.0D)) & 0xFFFFFFFFL);
        Long last = rolled.get(key);
        if (last != null && last == day) {
            return;
        }
        // One per village: someone already waiting around here counts.
        double reach = radius + 48.0D;
        if (!level.getEntitiesOfClass(ShadyVillager.class, new net.minecraft.world.phys.AABB(cx - reach, -64, cz - reach,
                cx + reach, 320, cz + reach)).isEmpty()) {
            rolled.put(key, day);
            return;
        }
        if (RAND.nextDouble() >= CHANCE) {
            rolled.put(key, day);
            return;
        }
        // Somewhere just outside the village, not right on top of the player. Try again next check if no spot.
        for (int attempt = 0; attempt < 16; attempt++) {
            double angle = RAND.nextDouble() * Math.PI * 2.0D;
            double dist = radius + 6.0D + RAND.nextDouble() * 10.0D;
            double x = cx + Math.cos(angle) * dist;
            double z = cz + Math.sin(angle) * dist;
            if (Math.hypot(x - player.getX(), z - player.getZ()) < 14.0D) {
                continue;
            }
            BlockPos column = BlockPos.containing(x, 0, z);
            if (!level.hasChunkAt(column)) {
                continue;
            }
            BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()
                    || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) {
                continue;
            }
            if (spawnAt(level, pos, 0) != null) {
                rolled.put(key, day);
                return;
            }
        }
    }
}
