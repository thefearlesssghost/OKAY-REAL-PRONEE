package com.pronemod;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;

/** Shared rules, run identically on the client and the server so both agree on the hitbox. */
public final class PoseLogic {
    /** Movement multiplier while crawling (same as sneaking). */
    public static final float CRAWL_SPEED = 0.3F;
    /** How long a wave lasts, in ticks. */
    public static final int WAVE_TICKS = 50;

    private PoseLogic() {
    }

    /** Whether the player is in a state where this pose makes sense at all. */
    public static boolean canUse(EntityPlayer player, Pose pose) {
        switch (pose) {
            case STANDING:
                return true;
            case WAVING:
                return player.isEntityAlive() && !player.isPlayerSleeping();
            case PRONE:
                return player.isEntityAlive()
                        && !player.isPlayerSleeping()
                        && !player.isRiding()
                        && !player.capabilities.isFlying;
            case SITTING:
            case LYING:
                return canUse(player, Pose.PRONE)
                        && player.onGround
                        && !player.isInWater()
                        && !player.isInLava();
            default:
                return false;
        }
    }

    /** True if a hitbox of the given height fits where the player is now. */
    public static boolean fits(EntityPlayer player, float height) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        AxisAlignedBB tall = new AxisAlignedBB(
                box.minX, box.minY, box.minZ,
                box.maxX, box.minY + height, box.maxZ);
        return player.worldObj.getCollidingBoundingBoxes(player, tall).isEmpty();
    }

    /**
     * Housekeeping on the request before working out the pose: waves end by themselves, and on the
     * client a request that no longer makes sense (you started flying, got knocked off your seat...) is dropped.
     */
    public static void tickRequest(EntityPlayer player, PoseState state, boolean client) {
        if (state.requested == Pose.WAVING && state.pose == Pose.WAVING && state.poseTicks >= WAVE_TICKS) {
            state.requested = Pose.STANDING;
        }
        if (client && state.requested != Pose.STANDING && !canUse(player, state.requested)) {
            state.requested = Pose.STANDING;
        }
    }

    /**
     * The pose to be in this tick. You get what you asked for if there's room; otherwise you stay as you
     * are (so getting up under a low ceiling waits until there's space).
     */
    public static Pose target(EntityPlayer player, PoseState state) {
        Pose want = state.requested;
        if (!canUse(player, want)) {
            want = Pose.STANDING;
        }
        if (want == state.pose) {
            return want;
        }
        // Standing <-> waving doesn't change the hitbox (and a seated player's box overlaps the seat anyway)
        if (!want.isLowered() && !state.pose.isLowered()) {
            return want;
        }
        if (fits(player, want.height)) {
            return want;
        }
        if (!canUse(player, state.pose)) {
            // Can't stay as we are and can't do what we wanted: drop to the lowest pose that fits
            if (canUse(player, Pose.PRONE) && fits(player, Pose.PRONE.height)) {
                return Pose.PRONE;
            }
            return want;
        }
        return state.pose;
    }

    /** Applies hitbox and eye height for the pose. Returns true if the pose changed. */
    public static boolean apply(EntityPlayer player, PoseState state, Pose pose) {
        boolean changed = pose != state.pose;
        state.poseTicks = changed ? 0 : state.poseTicks + 1;

        if (pose.isLowered()) {
            setHeight(player, pose.height);
            player.eyeHeight = pose.eyeHeight;
        } else if (changed && state.pose.isLowered()) {
            // Beds set their own tiny hitbox, so leave it alone while sleeping
            if (!player.isPlayerSleeping()) {
                setHeight(player, Pose.STANDING.height);
            }
            player.eyeHeight = Pose.STANDING.eyeHeight;
        }
        state.pose = pose;
        return changed;
    }

    /** Changes only the height; width stays 0.6 so the box never moves sideways into a wall. */
    private static void setHeight(EntityPlayer player, float height) {
        if (player.height == height) {
            return;
        }
        player.height = height;
        AxisAlignedBB box = player.getEntityBoundingBox();
        player.setEntityBoundingBox(new AxisAlignedBB(
                box.minX, box.minY, box.minZ,
                box.maxX, box.minY + height, box.maxZ));
    }
}
