package com.pronemod;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

/**
 * Sitting by a lit campfire (on a bench, stairs or a slab, or sitting or lying on the ground) slowly heals you.
 * Three or more people sitting around the same fire heal twice as fast. Server side, checked once a second.
 */
public final class CampfireWarmth {
    /** How close to the fire (blocks, across) you need to be. */
    public static final double RANGE = 4.5D;
    /** How many people resting by one fire it takes for the stronger effect. */
    public static final int CROWD = 3;

    private CampfireWarmth() {
    }

    /** On a seat, or sitting or lying on the ground. */
    public static boolean isResting(EntityPlayer player) {
        return player.ridingEntity instanceof EntitySeat || PoseState.poseOf(player).isStationary();
    }

    public static void tick(EntityPlayer player) {
        if (!ProneConfig.campfireWarmth || !player.isEntityAlive() || !isResting(player)) {
            return;
        }
        BlockPos fire = nearestLitFire(player.worldObj, player.posX, player.posY, player.posZ);
        if (fire == null) {
            return;
        }
        player.triggerAchievement(ProneAchievements.warmHands);

        int company = 0;
        for (EntityPlayer other : player.worldObj.playerEntities) {
            if (isResting(other) && other.isEntityAlive() && near(other, fire)) {
                company++;
            }
        }
        int amplifier = 0;
        if (company >= CROWD) {
            amplifier = 1;
            player.triggerAchievement(ProneAchievements.campfireStories);
        }

        // Top it up as it runs low, so it heals at its normal pace (and never cuts short a stronger potion)
        PotionEffect current = player.getActivePotionEffect(Potion.regeneration);
        if (current == null || current.getAmplifier() < amplifier
                || (current.getAmplifier() == amplifier && current.getDuration() < 30)) {
            player.addPotionEffect(new PotionEffect(Potion.regeneration.id, 100, amplifier, true, true));
        }
    }

    private static boolean near(EntityPlayer player, BlockPos fire) {
        double dx = player.posX - (fire.getX() + 0.5D);
        double dz = player.posZ - (fire.getZ() + 0.5D);
        double dy = player.posY - fire.getY();
        return dx * dx + dz * dz <= RANGE * RANGE && dy > -2.0D && dy < 2.0D;
    }

    /** The nearest lit campfire within RANGE across and a block or so up or down. */
    public static BlockPos nearestLitFire(World world, double x, double y, double z) {
        int r = MathHelper.ceiling_double_int(RANGE);
        BlockPos center = new BlockPos(x, y, z);
        BlockPos best = null;
        double bestDist = RANGE * RANGE;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos p = center.add(dx, dy, dz);
                    double ox = p.getX() + 0.5D - x;
                    double oz = p.getZ() + 0.5D - z;
                    double dist = ox * ox + oz * oz;
                    if (dist <= bestDist && BlockCampfire.isLit(world.getBlockState(p))) {
                        best = p;
                        bestDist = dist;
                    }
                }
            }
        }
        return best;
    }
}
