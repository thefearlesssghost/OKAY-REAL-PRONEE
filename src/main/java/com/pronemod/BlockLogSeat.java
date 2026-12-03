package com.pronemod;

import net.minecraft.block.Block;
import net.minecraft.block.BlockPlanks;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.properties.PropertyEnum;
import net.minecraft.block.state.BlockState;
import net.minecraft.block.state.IBlockState;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import java.util.List;

/**
 * A log bench: a log lying on its side, half a block tall, in any of the six woods. Right-click it to sit
 * (it always works as a seat, even with stair and slab seats turned off). Put a few around a campfire and
 * everyone sitting on them turns to face the fire.
 *
 * Models: assets/pronemod/models/block/log_seat_*.json. Metadata: wood type in the low 3 bits, 8 = runs east-west.
 */
public class BlockLogSeat extends Block {
    public static final PropertyEnum<BlockPlanks.EnumType> VARIANT =
            PropertyEnum.create("variant", BlockPlanks.EnumType.class);
    /** Which way the log runs. */
    public static final PropertyEnum<EnumFacing.Axis> AXIS =
            PropertyEnum.create("axis", EnumFacing.Axis.class, EnumFacing.Axis.X, EnumFacing.Axis.Z);

    /** How far out (in blocks, from the bench) a campfire can be and still have you turn to face it. */
    public static final double FIRE_RANGE = 6.0D;

    /** Half a block tall, so the seat surface lines up with slabs and stairs; 10 pixels thick. */
    private static final float HEIGHT = 0.5F;
    private static final float NEAR = 3.0F / 16.0F;
    private static final float FAR = 13.0F / 16.0F;

    public BlockLogSeat() {
        super(Material.wood);
        setHardness(2.0F);
        setStepSound(soundTypeWood);
        setCreativeTab(CreativeTabs.tabDecorations);
        setDefaultState(blockState.getBaseState()
                .withProperty(VARIANT, BlockPlanks.EnumType.OAK)
                .withProperty(AXIS, EnumFacing.Axis.Z));
        setBlockBoundsForItemRender();
    }

    // ---- placing --------------------------------------------------------------------------------

    /** The log runs across the way you're looking, like a bench set down in front of you. */
    @Override
    public IBlockState onBlockPlaced(World world, BlockPos pos, EnumFacing facing, float hitX, float hitY, float hitZ,
                                     int meta, EntityLivingBase placer) {
        EnumFacing.Axis look = placer.getHorizontalFacing().getAxis();
        return getStateFromMeta(meta & 7)
                .withProperty(AXIS, look == EnumFacing.Axis.Z ? EnumFacing.Axis.X : EnumFacing.Axis.Z);
    }

    @Override
    public int damageDropped(IBlockState state) {
        return state.getValue(VARIANT).getMetadata();
    }

    @Override
    public void getSubBlocks(Item item, CreativeTabs tab, List<ItemStack> list) {
        for (BlockPlanks.EnumType type : BlockPlanks.EnumType.values()) {
            list.add(new ItemStack(item, 1, type.getMetadata()));
        }
    }

    // ---- sitting --------------------------------------------------------------------------------

    /**
     * Which way someone sitting on this bench faces: toward the nearest campfire if there is one close by,
     * otherwise straight off whichever side of the log you're looking toward.
     */
    public static float seatYaw(World world, BlockPos pos, IBlockState state, EntityPlayer player) {
        BlockPos fire = nearestCampfire(world, pos);
        if (fire != null) {
            return SeatLogic.yawToward(pos, fire);
        }
        // Off the side of the log: the two choices are a half turn apart, pick the one nearer your view
        float side = state.getValue(AXIS) == EnumFacing.Axis.X ? 0.0F : 90.0F;
        float diff = MathHelper.wrapAngleTo180_float(player.rotationYaw - side);
        return Math.abs(diff) <= 90.0F ? side : side + 180.0F;
    }

    /** Any campfire (lit or not) within FIRE_RANGE across and a block up or down. */
    public static BlockPos nearestCampfire(World world, BlockPos pos) {
        int r = MathHelper.ceiling_double_int(FIRE_RANGE);
        BlockPos best = null;
        double bestDist = FIRE_RANGE * FIRE_RANGE + 0.01D;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    double dist = dx * dx + dz * dz;
                    if (dist >= bestDist || (dx == 0 && dz == 0)) {
                        continue;
                    }
                    BlockPos p = pos.add(dx, dy, dz);
                    if (world.getBlockState(p).getBlock() instanceof BlockCampfire) {
                        best = p;
                        bestDist = dist;
                    }
                }
            }
        }
        return best;
    }

    // ---- shape ----------------------------------------------------------------------------------

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess world, BlockPos pos) {
        IBlockState state = world.getBlockState(pos);
        if (state.getBlock() == this) {
            setBounds(state.getValue(AXIS));
        }
    }

    @Override
    public void setBlockBoundsForItemRender() {
        setBounds(EnumFacing.Axis.Z);
    }

    private void setBounds(EnumFacing.Axis axis) {
        if (axis == EnumFacing.Axis.X) {
            setBlockBounds(0.0F, 0.0F, NEAR, 1.0F, HEIGHT, FAR);
        } else {
            setBlockBounds(NEAR, 0.0F, 0.0F, FAR, HEIGHT, 1.0F);
        }
    }

    /** Worked out from the state, not from whatever bounds were last set (those are shared by every bench). */
    @Override
    public AxisAlignedBB getCollisionBoundingBox(World world, BlockPos pos, IBlockState state) {
        double x = pos.getX();
        double y = pos.getY();
        double z = pos.getZ();
        if (state.getValue(AXIS) == EnumFacing.Axis.X) {
            return new AxisAlignedBB(x, y, z + NEAR, x + 1.0D, y + HEIGHT, z + FAR);
        }
        return new AxisAlignedBB(x + NEAR, y, z, x + FAR, y + HEIGHT, z + 1.0D);
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean isFullCube() {
        return false;
    }

    // ---- state <-> metadata ---------------------------------------------------------------------

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState()
                .withProperty(VARIANT, BlockPlanks.EnumType.byMetadata(meta & 7))
                .withProperty(AXIS, (meta & 8) != 0 ? EnumFacing.Axis.X : EnumFacing.Axis.Z);
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(VARIANT).getMetadata() | (state.getValue(AXIS) == EnumFacing.Axis.X ? 8 : 0);
    }

    @SuppressWarnings("rawtypes")
    @Override
    protected BlockState createBlockState() {
        return new BlockState(this, new IProperty[]{AXIS, VARIANT});
    }
}
