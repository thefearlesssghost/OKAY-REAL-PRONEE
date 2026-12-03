package com.pronemod;

import net.minecraft.block.Block;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;


/**
 * Sitting on stairs and slabs. You ride an invisible {@link EntitySeat}, so the game handles keeping you in
 * place, other players seeing it, and sneak to get up; this works out where to sit and where to stand back up.
 *
 * The body measurements come from tools/posecheck.py (pose "seat"): thighs flat along the seat, hands by your sides.
 */
public final class SeatLogic {
    /**
     * From the seat surface down to the player's feet position. Every seat surface is half a block up, so this
     * puts the bottom of the player's hitbox exactly on the bottom of the seat block: it never dips into the
     * block underneath (where it would touch lava, cactus and so on).
     */
    public static final double FEET_BELOW_SEAT = 0.5D;
    /** For the thighs to rest on the seat, the model is drawn this much lower than the feet position. */
    public static final float RENDER_DROP = 0.5933F - 0.5F;
    /** How far the body reaches behind the hips (with a chestplate): you sit with your back against a stair. */
    public static final double BACK_DEPTH = 0.1758D;
    /** Hips to toes, and seat to the top of the head (with armor). */
    public static final double LEG_REACH = 0.77D;
    public static final double SEATED_HEIGHT = 1.17D;

    /** Rider offset for vanilla's riding code: rider y = seat y + this + rider.getYOffset() (-0.35 for players). */
    public static final double RIDER_Y_OFFSET = 0.35D - FEET_BELOW_SEAT;

    private static final double GAP = 0.01D;

    private SeatLogic() {
    }

    /** Where to sit on a block: the hips (x, z), the seat surface (y), which way you face, and the block. */
    public static final class Seat {
        public final BlockPos pos;
        public final double x;
        public final double y;
        public final double z;
        public final float yaw;
        /** Stairs have a backrest; slabs don't. */
        public final boolean hasBack;

        Seat(BlockPos pos, double x, double y, double z, float yaw, boolean hasBack) {
            this.pos = pos;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.hasBack = hasBack;
        }
    }

    /**
     * The seat on this block, or null if it isn't something to sit on: the right way up stairs (not an inside
     * corner, there's no room for your legs) or a bottom slab.
     */
    public static Seat find(World world, BlockPos pos, EntityPlayer player) {
        return find(world, pos, player, true);
    }

    /**
     * As above. Benches and slabs turn you to face a campfire close by (a scan of the blocks around),
     * which only matters when you sit down: the once-a-tick "is my seat still there?" check skips it.
     */
    private static Seat find(World world, BlockPos pos, EntityPlayer player, boolean faceFire) {
        IBlockState state = world.getBlockState(pos);
        Block block = state.getBlock();
        if (block instanceof BlockLogSeat) {
            // No backrest: sit in the middle of the log
            float yaw = faceFire ? BlockLogSeat.seatYaw(world, pos, state, player) : 0.0F;
            return new Seat(pos, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, yaw, false);
        }
        if (block instanceof BlockStairs) {
            // Other mods' stairs and slabs extend vanilla's but may not keep its properties: check before reading
            if (!has(state, BlockStairs.HALF) || !has(state, BlockStairs.FACING)
                    || state.getValue(BlockStairs.HALF) != BlockStairs.EnumHalf.BOTTOM) {
                return null;
            }
            IBlockState actual = block.getActualState(state, world, pos);
            if (has(actual, BlockStairs.SHAPE)) {
                BlockStairs.EnumShape shape = actual.getValue(BlockStairs.SHAPE);
                if (shape == BlockStairs.EnumShape.INNER_LEFT || shape == BlockStairs.EnumShape.INNER_RIGHT) {
                    return null;
                }
            }
            // The tall part is on the side the stairs face; you sit on the low step with your back to it
            EnumFacing front = state.getValue(BlockStairs.FACING).getOpposite();
            double off = BACK_DEPTH + GAP;
            return new Seat(pos,
                    pos.getX() + 0.5D + front.getFrontOffsetX() * off,
                    pos.getY() + 0.5D,
                    pos.getZ() + 0.5D + front.getFrontOffsetZ() * off,
                    front.getHorizontalIndex() * 90.0F, true);
        }
        if (block instanceof BlockSlab) {
            BlockSlab slab = (BlockSlab) block;
            if (slab.isDouble() || !has(state, BlockSlab.HALF)
                    || state.getValue(BlockSlab.HALF) != BlockSlab.EnumBlockHalf.BOTTOM) {
                return null;
            }
            // No backrest: sit in the middle, facing a campfire close by, or else the way you were looking
            // (to the nearest eighth of a turn)
            BlockPos fire = faceFire ? BlockLogSeat.nearestCampfire(world, pos) : null;
            float yaw = fire != null ? yawToward(pos, fire)
                    : Math.round(MathHelper.wrapAngleTo180_float(player.rotationYaw) / 45.0F) * 45.0F;
            return new Seat(pos, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, yaw, false);
        }
        return null;
    }

    /** The yaw that faces from the middle of one block to the middle of another. */
    public static float yawToward(BlockPos from, BlockPos to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        return (float) (Math.atan2(-dx, dz) * 180.0D / Math.PI);
    }

    /** Log benches are made for sitting: they work even with stair and slab seats turned off. */
    public static boolean isBench(World world, BlockPos pos) {
        return world.getBlockState(pos).getBlock() instanceof BlockLogSeat;
    }

    private static boolean has(IBlockState state, IProperty<?> property) {
        return state.getPropertyNames().contains(property);
    }

    /** Whether the block is still the same kind of seat (it might have been broken or turned over). */
    public static boolean stillThere(World world, BlockPos pos, EntityPlayer rider) {
        return find(world, pos, rider, false) != null;
    }

    /** Room for the seated body (above the seat) and the legs (out in front, just above it). */
    public static boolean hasRoom(World world, Seat seat, EntityPlayer player) {
        double behind = seat.hasBack ? BACK_DEPTH : 0.3D;
        return free(world, player, seat, -behind, 0.25D, 0.3D, 0.02D, SEATED_HEIGHT)
                && free(world, player, seat, 0.0D, LEG_REACH, 0.27D, 0.02D, 0.3D);
    }

    public static boolean occupied(World world, BlockPos pos) {
        AxisAlignedBB cell = new AxisAlignedBB(pos, pos.add(1, 1, 1));
        return !world.getEntitiesWithinAABB(EntitySeat.class, cell).isEmpty();
    }

    /**
     * Checks a box in the seat's own frame (along = forward from the hips, across = sideways, heights from the
     * seat surface) with small probes, the same way the pose code checks bodies: works at any angle.
     */
    private static boolean free(World world, Entity entity, Seat seat, double along0, double along1,
                                double halfAcross, double y0, double y1) {
        final double r = 0.1D;
        double fx = -MathHelper.sin(seat.yaw * (float) Math.PI / 180.0F);
        double fz = MathHelper.cos(seat.yaw * (float) Math.PI / 180.0F);
        int nAlong = Math.max(1, (int) Math.ceil((along1 - along0 - 2 * r) / 0.2D));
        int nAcross = Math.max(1, (int) Math.ceil((2 * halfAcross - 2 * r) / 0.2D));
        for (int i = 0; i <= nAlong; i++) {
            double a = along0 + r + (along1 - along0 - 2 * r) * i / nAlong;
            for (int j = 0; j <= nAcross; j++) {
                double b = -halfAcross + r + (2 * halfAcross - 2 * r) * j / nAcross;
                double x = seat.x + fx * a - fz * b;
                double z = seat.z + fz * a + fx * b;
                AxisAlignedBB probe = new AxisAlignedBB(x - r, seat.y + y0, z - r, x + r, seat.y + y1, z + r);
                if (!world.getCollidingBoundingBoxes(entity, probe).isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    // ---- server: sitting down and getting up ----------------------------------------------------

    /** Server: a client asked to sit on this block. */
    public static void sit(EntityPlayer player, BlockPos pos) {
        World world = player.worldObj;
        boolean bench = isBench(world, pos);
        if ((!bench && (!ProneConfig.seats || (ProneConfig.seatsNeedEmptyHand && player.getHeldItem() != null)))
                || player.isRiding() || player.isPlayerSleeping() || !player.isEntityAlive()
                || player.isSpectator() || player.isSneaking()) {
            return;
        }
        Seat seat = find(world, pos, player);
        if (seat == null || player.getDistanceSq(seat.x, seat.y, seat.z) > 6.0D * 6.0D) {
            return;
        }
        if (occupied(world, pos)) {
            ProneMod.status(player, "seat.pronemod.taken");
            return;
        }
        if (!hasRoom(world, seat, player)) {
            ProneMod.status(player, "seat.pronemod.noroom");
            return;
        }
        PoseState state = PoseState.get(player);
        if (state != null) {
            state.requested = Pose.STANDING;
        }
        EntitySeat entity = new EntitySeat(world, seat);
        world.spawnEntityInWorld(entity);
        // Face out from the seat; the mount packet carries the new direction to the client
        player.rotationYaw = seat.yaw;
        player.rotationYawHead = seat.yaw;
        player.mountEntity(entity);
        Block.SoundType sound = world.getBlockState(pos).getBlock().stepSound;
        world.playSoundEffect(seat.x, seat.y, seat.z, sound.getStepSound(),
                sound.getVolume() * 0.5F, sound.getFrequency() * 0.9F);
        player.triggerAchievement(ProneAchievements.takeASeat);
    }

    /** Server: gets the player off their seat and onto their feet somewhere sensible. */
    public static void standUp(Entity rider) {
        if (!(rider.ridingEntity instanceof EntitySeat)) {
            return;
        }
        EntitySeat seat = (EntitySeat) rider.ridingEntity;
        rider.mountEntity(null);
        if (rider instanceof EntityPlayer) {
            placeStanding((EntityPlayer) rider, seat);
        }
    }

    /**
     * Vanilla's dismount picks any free spot nearby (sometimes behind the stairs). Prefer, in order: the floor in
     * front of the seat, a step in front of it, the seat itself, the top of the block.
     */
    private static void placeStanding(EntityPlayer player, EntitySeat seat) {
        World world = player.worldObj;
        BlockPos pos = seat.getSeatBlock();
        double fx = -MathHelper.sin(seat.rotationYaw * (float) Math.PI / 180.0F);
        double fz = MathHelper.cos(seat.rotationYaw * (float) Math.PI / 180.0F);
        double cx = pos.getX() + 0.5D;
        double cz = pos.getZ() + 0.5D;
        double[][] spots = {
                {cx + fx * 0.85D, pos.getY(), cz + fz * 0.85D},
                {cx + fx * 0.85D, pos.getY() + 0.5D, cz + fz * 0.85D},
                {cx + fx * 0.31D, pos.getY() + 0.5D, cz + fz * 0.31D},
                {cx, pos.getY() + 1.0D, cz},
        };
        for (double[] s : spots) {
            AxisAlignedBB box = new AxisAlignedBB(s[0] - 0.3D, s[1] + 0.001D, s[2] - 0.3D,
                    s[0] + 0.3D, s[1] + 1.8D, s[2] + 0.3D);
            if (world.getCollidingBoundingBoxes(player, box).isEmpty()) {
                player.setPositionAndUpdate(s[0], s[1] + 0.001D, s[2]);
                return;
            }
        }
        // Nowhere better: keep vanilla's choice
    }
}
