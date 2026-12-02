package com.pronemod;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.properties.PropertyDirection;
import net.minecraft.block.properties.PropertyInteger;
import net.minecraft.block.state.BlockState;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A burger sitting on the ground: 1 to 3 patties, with bacon on up to all of them.
 *
 * Right-click to take a bite (4 bites, worth the same food as eating everything that went into it). Right-click
 * with another burger to stack it on top, or with cooked bacon to add a rasher. Each bite takes a mouthful out
 * of the side that faced you when you put it down.
 *
 * Every stack is its own block (one per patty/bacon count), so the block's 4 bits of metadata stay free for
 * facing and bites. Stacks taller than a block need the space above them to stay empty.
 * Models: assets/pronemod/models/block/*_bite0-3.json, made by tools/burgermodel.py.
 */
public class BlockBurger extends Block {
    public static final PropertyDirection FACING = PropertyDirection.create("facing", EnumFacing.Plane.HORIZONTAL);
    public static final PropertyInteger BITES = PropertyInteger.create("bites", 0, 3);

    public static final int MAX_PATTIES = 3;
    private static final BlockBurger[][] STACKS = new BlockBurger[MAX_PATTIES + 1][MAX_PATTIES + 1];

    private static final float BITE_SATURATION = 0.9F;

    /** How far (in pixels) the front edge has gone back after each bite, matching the models. */
    private static final float[] FRONT_EDGE = {1.0F, 2.0F, 4.6F, 7.4F};
    private static final float SIDE = 1.0F / 16.0F;

    public final int patties;
    /** How many of the patties have bacon on them (always the top ones). */
    public final int bacon;
    /** Hunger restored by each of the 4 bites; adds up to everything that went into it. */
    private final int[] biteFood;
    /** In blocks; more than 1 for the tall stacks. */
    private final float height;

    public BlockBurger(int patties, int bacon) {
        super(Material.cake);
        this.patties = patties;
        this.bacon = bacon;
        this.height = (12.0F + 3.0F * (patties - 1) + bacon) / 16.0F;
        this.biteFood = splitIntoBites(patties * ProneConfig.burgerHunger + bacon * ProneConfig.baconHunger);
        setHardness(0.5F);
        setStepSound(soundTypeCloth);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH).withProperty(BITES, 0));
        setBlockBounds(SIDE, 0.0F, SIDE, 1.0F - SIDE, height, 1.0F - SIDE);
        STACKS[patties][bacon] = this;
    }

    /** The block for a stack, or null if there's no such stack (too many patties, more bacon than patties). */
    public static BlockBurger get(int patties, int bacon) {
        if (patties < 1 || patties > MAX_PATTIES || bacon < 0 || bacon > patties) {
            return null;
        }
        return STACKS[patties][bacon];
    }

    /** 4 bites; any leftover goes to the first bites (10 -> 3, 3, 2, 2). */
    private static int[] splitIntoBites(int total) {
        int[] bites = new int[4];
        for (int i = 0; i < 4; i++) {
            bites[i] = total / 4 + (i < total % 4 ? 1 : 0);
        }
        return bites;
    }

    /** Pokes up into the block above. */
    public boolean isTall() {
        return height > 1.0F;
    }

    // ---- right-click: bite, stack, add bacon --------------------------------------------------------

    @Override
    public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player,
                                    EnumFacing side, float hitX, float hitY, float hitZ) {
        if (world.isRemote) {
            return true; // the server decides what happens; this just swings your arm
        }
        ItemStack held = player.getHeldItem();
        if (held != null && held.getItem() instanceof ItemBurger) {
            stack(world, pos, state, player, held, ((ItemBurger) held.getItem()).hasBacon ? 1 : 0, 1);
            return true;
        }
        if (held != null && held.getItem() == ProneMod.cookedBacon) {
            stack(world, pos, state, player, held, 1, 0);
            return true;
        }
        bite(world, pos, state, player);
        return true;
    }

    private void bite(World world, BlockPos pos, IBlockState state, EntityPlayer player) {
        // Like cake: you need to be hungry (creative players can always take a bite, for fun)
        boolean creative = player.capabilities.isCreativeMode;
        if (!creative && !player.canEat(false)) {
            return;
        }
        int bites = state.getValue(BITES);
        if (!creative) {
            player.getFoodStats().addStats(biteFood[bites], BITE_SATURATION);
        }

        double x = pos.getX() + 0.5D;
        double y = pos.getY() + height * 0.5D;
        double z = pos.getZ() + 0.5D;
        world.playSoundEffect(x, y, z, "random.eat", 0.6F, 0.9F + world.rand.nextFloat() * 0.2F);
        if (bacon > 0) {
            world.playSoundEffect(x, y, z, ProneMod.MODID + ":food.crunch", 0.5F, 0.9F + world.rand.nextFloat() * 0.2F);
        }
        crumbs(world, x, y, z, 10);

        if (bites >= 3) {
            world.setBlockToAir(pos);
            world.playSoundEffect(x, y, z, "random.burp", 0.5F, world.rand.nextFloat() * 0.1F + 0.9F);
        } else {
            world.setBlockState(pos, state.withProperty(BITES, bites + 1), 3);
        }
    }

    /** Adds a patty (from a burger, with or without bacon) and/or a rasher of bacon on top. */
    private void stack(World world, BlockPos pos, IBlockState state, EntityPlayer player, ItemStack held,
                       int addBacon, int addPatties) {
        if (state.getValue(BITES) > 0) {
            ProneMod.status(player, "burger.pronemod.bitten");
            return;
        }
        BlockBurger next = get(patties + addPatties, bacon + addBacon);
        if (next == null) {
            ProneMod.status(player, addPatties > 0 ? "burger.pronemod.toohigh" : "burger.pronemod.fullbacon");
            return;
        }
        if (!hasRoomToGrow(world, pos, next)) {
            ProneMod.status(player, "burger.pronemod.noroom");
            return;
        }
        world.setBlockState(pos, next.getDefaultState().withProperty(FACING, state.getValue(FACING)), 3);
        if (!player.capabilities.isCreativeMode) {
            --held.stackSize;
        }
        double x = pos.getX() + 0.5D;
        double z = pos.getZ() + 0.5D;
        world.playSoundEffect(x, pos.getY() + next.height, z, stepSound.getPlaceSound(),
                (stepSound.getVolume() + 1.0F) / 2.0F, stepSound.getFrequency() * 0.8F);
        if (addBacon > 0 && addPatties == 0) {
            world.playSoundEffect(x, pos.getY() + next.height, z, ProneMod.MODID + ":food.crunch", 0.4F, 1.2F);
        }
        if (next.patties == MAX_PATTIES) {
            player.triggerAchievement(ProneAchievements.tripleDecker);
            if (next.bacon == MAX_PATTIES) {
                player.triggerAchievement(ProneAchievements.fullStack);
            }
        }
    }

    /** The space the bigger stack would take up has to be free: no block above a tall stack, nobody standing on it. */
    private boolean hasRoomToGrow(World world, BlockPos pos, BlockBurger next) {
        if (next.isTall() && !world.isAirBlock(pos.up())) {
            return false;
        }
        AxisAlignedBB grown = new AxisAlignedBB(pos.getX() + SIDE, pos.getY() + height, pos.getZ() + SIDE,
                pos.getX() + 1.0F - SIDE, pos.getY() + next.height, pos.getZ() + 1.0F - SIDE);
        return world.checkNoEntityCollision(grown);
    }

    private void crumbs(World world, double x, double y, double z, int count) {
        if (world instanceof WorldServer) {
            ((WorldServer) world).spawnParticle(EnumParticleTypes.ITEM_CRACK, x, y, z, count,
                    0.2D, 0.15D, 0.2D, 0.05D, Item.getIdFromItem(bacon > 0 ? ProneMod.baconBurger : ProneMod.burger));
        }
    }

    /** Faces the player who placed it, so the first bite is on your side. */
    @Override
    public IBlockState onBlockPlaced(World world, BlockPos pos, EnumFacing facing, float hitX, float hitY, float hitZ,
                                     int meta, EntityLivingBase placer) {
        return getDefaultState().withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }

    // ---- staying put ----------------------------------------------------------------------------

    @Override
    public boolean canPlaceBlockAt(World world, BlockPos pos) {
        return super.canPlaceBlockAt(world, pos) && canSitOn(world, pos);
    }

    @Override
    public void onNeighborBlockChange(World world, BlockPos pos, IBlockState state, Block neighborBlock) {
        if (!canSitOn(world, pos)) {
            dropBlockAsItem(world, pos, state, 0);
            world.setBlockToAir(pos);
        } else if (isTall() && !world.isAirBlock(pos.up())) {
            squash(world, pos, state);
        }
    }

    /** Needs something solid underneath, and not another burger (stack them by right-clicking instead). */
    private static boolean canSitOn(World world, BlockPos pos) {
        Block below = world.getBlockState(pos.down()).getBlock();
        return below.getMaterial().isSolid() && !(below instanceof BlockBurger);
    }

    /**
     * Something landed in the space above a tall stack (sand, water, a piston...): the top layers pop off until
     * it fits in one block again. Unbitten layers come off as burgers; bitten ones are lost.
     */
    private void squash(World world, BlockPos pos, IBlockState state) {
        if (world.isRemote) {
            return;
        }
        boolean whole = state.getValue(BITES) == 0;
        List<ItemStack> popped = new ArrayList<ItemStack>();
        BlockBurger left = this;
        while (left.isTall()) {
            boolean topHasBacon = left.bacon > 0;
            popped.add(new ItemStack(topHasBacon ? ProneMod.baconBurger : ProneMod.burger));
            left = get(left.patties - 1, left.bacon - (topHasBacon ? 1 : 0));
        }
        world.setBlockState(pos, left.getDefaultState()
                .withProperty(FACING, state.getValue(FACING))
                .withProperty(BITES, state.getValue(BITES)), 3);
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 0.8D;
        double z = pos.getZ() + 0.5D;
        world.playSoundEffect(x, y, z, "mob.slime.small", 0.8F, 0.8F + world.rand.nextFloat() * 0.2F);
        crumbs(world, x, y, z, 16);
        if (whole) {
            for (ItemStack stack : popped) {
                EntityItem item = new EntityItem(world, x, y, z, stack);
                item.setDefaultPickupDelay();
                world.spawnEntityInWorld(item);
            }
        }
    }

    /** An untouched stack comes apart into the burgers it was made from; a bitten one is gone, like cake. */
    @Override
    public List<ItemStack> getDrops(IBlockAccess world, BlockPos pos, IBlockState state, int fortune) {
        List<ItemStack> drops = new ArrayList<ItemStack>();
        if (state.getValue(BITES) == 0) {
            if (bacon > 0) {
                drops.add(new ItemStack(ProneMod.baconBurger, bacon));
            }
            if (patties > bacon) {
                drops.add(new ItemStack(ProneMod.burger, patties - bacon));
            }
        }
        return drops;
    }

    @Override
    public Item getItemDropped(IBlockState state, Random rand, int fortune) {
        return bacon > 0 ? ProneMod.baconBurger : ProneMod.burger;
    }

    @Override
    public Item getItem(World world, BlockPos pos) {
        return bacon > 0 ? ProneMod.baconBurger : ProneMod.burger;
    }

    // ---- shape ----------------------------------------------------------------------------------

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean isFullCube() {
        return false;
    }

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess world, BlockPos pos) {
        float[] b = bounds(world.getBlockState(pos));
        setBlockBounds(b[0], 0.0F, b[1], b[2], height, b[3]);
    }

    @Override
    public AxisAlignedBB getCollisionBoundingBox(World world, BlockPos pos, IBlockState state) {
        float[] b = bounds(state);
        return new AxisAlignedBB(pos.getX() + b[0], pos.getY(), pos.getZ() + b[1],
                pos.getX() + b[2], pos.getY() + height, pos.getZ() + b[3]);
    }

    /** minX, minZ, maxX, maxZ (0-1) of what's left, turned to face the right way. */
    private static float[] bounds(IBlockState state) {
        if (!(state.getBlock() instanceof BlockBurger)) {
            return new float[]{SIDE, SIDE, 1.0F - SIDE, 1.0F - SIDE};
        }
        float front = FRONT_EDGE[state.getValue(BITES)] / 16.0F;
        float lo = SIDE;
        float hi = 1.0F - SIDE;
        switch (state.getValue(FACING)) {
            case SOUTH:
                return new float[]{lo, lo, hi, 1.0F - front};
            case EAST:
                return new float[]{lo, lo, 1.0F - front, hi};
            case WEST:
                return new float[]{front, lo, hi, hi};
            case NORTH:
            default:
                return new float[]{lo, front, hi, hi};
        }
    }

    // ---- state <-> metadata (2 bits facing, 2 bits bites) ---------------------------------------

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState()
                .withProperty(FACING, EnumFacing.getHorizontal(meta & 3))
                .withProperty(BITES, (meta >> 2) & 3);
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(FACING).getHorizontalIndex() | (state.getValue(BITES) << 2);
    }

    @SuppressWarnings("rawtypes")
    @Override
    protected BlockState createBlockState() {
        return new BlockState(this, new IProperty[]{FACING, BITES});
    }
}
