package com.pronemod.client;

import com.pronemod.Pose;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;

/**
 * Keeps posed bodies out of walls. A lying body is about 2 blocks long but the hitbox is a 0.6 square,
 * so: sitting/lying picks a direction that has room, and a prone body slides back from walls ahead of it.
 * Sizes are the measured model sizes (with armor), centred on the player.
 */
public final class PoseSpace {
    private static final float PRONE_HALF_LENGTH = 1.0F;
    private static final float SIT_HALF_LENGTH = 0.93F;
    private static final float SIT_HALF_WIDTH = 0.62F;
    private static final float SIT_HEIGHT = 1.43F;
    private static final float LIE_HALF_LENGTH = 1.03F;
    private static final float LIE_HALF_WIDTH = 0.58F;
    private static final float LIE_HEIGHT = 0.89F;

    /** Tried in this order, relative to where you're looking. */
    private static final float[] TURNS = {0, 45, -45, 90, -90, 135, -135, 180};

    private PoseSpace() {
    }

    /** A body direction where the whole sitting/lying body fits, or null if there's nowhere. */
    public static Float findBodyYaw(EntityPlayer player, Pose pose) {
        for (float turn : TURNS) {
            float yaw = MathHelper.wrapAngleTo180_float(player.rotationYaw + turn);
            if (bodyFits(player, pose, yaw)) {
                return yaw;
            }
        }
        return null;
    }

    private static boolean bodyFits(EntityPlayer player, Pose pose, float yaw) {
        float halfLength = pose == Pose.SITTING ? SIT_HALF_LENGTH : LIE_HALF_LENGTH;
        float halfWidth = pose == Pose.SITTING ? SIT_HALF_WIDTH : LIE_HALF_WIDTH;
        float height = pose == Pose.SITTING ? SIT_HEIGHT : LIE_HEIGHT;

        AxisAlignedBB box = player.getEntityBoundingBox();
        double cx = (box.minX + box.maxX) / 2.0D;
        double cz = (box.minZ + box.maxZ) / 2.0D;
        double fx = -MathHelper.sin(yaw * (float) Math.PI / 180.0F);
        double fz = MathHelper.cos(yaw * (float) Math.PI / 180.0F);

        // Probe the body's footprint with small boxes (0.2 wide, no more than 0.25 apart)
        int along = (int) Math.ceil(halfLength * 2.0F / 0.25F);
        int across = (int) Math.ceil(halfWidth * 2.0F / 0.25F);
        for (int i = 0; i <= along; i++) {
            double a = -halfLength + i * (halfLength * 2.0D / along);
            for (int j = 0; j <= across; j++) {
                double b = -halfWidth + j * (halfWidth * 2.0D / across);
                double x = cx + fx * a - fz * b;
                double z = cz + fz * a + fx * b;
                AxisAlignedBB probe = new AxisAlignedBB(x - 0.1D, box.minY + 0.02D, z - 0.1D,
                        x + 0.1D, box.minY + height, z + 0.1D);
                if (!player.worldObj.getCollidingBoundingBoxes(player, probe).isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * How far (in blocks) to slide a prone body backwards so its head and hands stop at a wall in
     * front instead of going into it. Negative slides it forward away from a wall behind.
     */
    public static float proneSlide(EntityPlayer player) {
        float yaw = player.renderYawOffset * (float) Math.PI / 180.0F;
        double fx = -MathHelper.sin(yaw);
        double fz = MathHelper.cos(yaw);
        double ahead = freeDistance(player, fx, fz, PRONE_HALF_LENGTH + 0.1D);
        double behind = freeDistance(player, -fx, -fz, PRONE_HALF_LENGTH + 0.1D);
        double lo = PRONE_HALF_LENGTH - ahead;  // need to slide back at least this much
        double hi = behind - PRONE_HALF_LENGTH; // can slide back at most this much
        double slide = lo <= hi ? Math.max(lo, Math.min(hi, 0.0D)) : (lo + hi) / 2.0D;
        return (float) Math.max(-1.0D, Math.min(1.0D, slide));
    }

    /** Where the arms sweep, in blocks ahead of the player's centre (the shoulders are 0.34 ahead). */
    private static final double[] CRAWL_PROBE_AHEAD = {0.35D, 0.6D, 0.85D};

    /**
     * How far one arm (side +1 right, -1 left) can sweep out while crawling before it would reach a wall:
     * the free distance to that side along where the arms go, turned into an angle.
     */
    public static float crawlSweep(EntityPlayer player, float slide, int side) {
        float yaw = player.renderYawOffset * (float) Math.PI / 180.0F;
        double fx = -MathHelper.sin(yaw);
        double fz = MathHelper.cos(yaw);
        // The body's right-hand side (facing south, your right is west)
        double sx = -fz * side;
        double sz = fx * side;
        AxisAlignedBB box = player.getEntityBoundingBox();
        double cx = (box.minX + box.maxX) / 2.0D;
        double cz = (box.minZ + box.maxZ) / 2.0D;
        double room = 2.0D;
        for (double ahead : CRAWL_PROBE_AHEAD) {
            double a = ahead - slide;
            room = Math.min(room, sideRoom(player, cx + fx * a, cz + fz * a, sx, sz));
        }
        return PoseRenderer.sweepForRoom((float) room);
    }

    private static double sideRoom(EntityPlayer player, double x, double z, double dx, double dz) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        for (double d = 0.45D; d <= 1.0D; d += 0.05D) {
            double px = x + dx * d;
            double pz = z + dz * d;
            AxisAlignedBB probe = new AxisAlignedBB(px - 0.06D, box.minY + 0.05D, pz - 0.06D,
                    px + 0.06D, box.minY + 0.5D, pz + 0.06D);
            if (!player.worldObj.getCollidingBoundingBoxes(player, probe).isEmpty()) {
                return d - 0.06D;
            }
        }
        return 2.0D;
    }

    /** Distance from the player's centre to the first obstacle in a direction, up to max. */
    private static double freeDistance(EntityPlayer player, double dx, double dz, double max) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        double cx = (box.minX + box.maxX) / 2.0D;
        double cz = (box.minZ + box.maxZ) / 2.0D;
        for (double d = 0.3D; d <= max; d += 0.05D) {
            double x = cx + dx * d;
            double z = cz + dz * d;
            AxisAlignedBB probe = new AxisAlignedBB(x - 0.15D, box.minY + 0.05D, z - 0.15D,
                    x + 0.15D, box.minY + 0.75D, z + 0.15D);
            if (!player.worldObj.getCollidingBoundingBoxes(player, probe).isEmpty()) {
                return Math.max(0.3D, d - 0.15D);
            }
        }
        return max;
    }
}
