package com.pronemod;

import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.properties.PropertyDirection;
import net.minecraft.block.state.BlockState;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * A campfire: four logs and a fire you can cook on.
 *
 * Right-click with raw food to lay it on the fire (4 at a time, cooks in 30 seconds and pops off cooked; bacon
 * is thin, so twice as fast). Gives light, smokes, crackles, hurts whatever stands in it. Put it out with a
 * shovel or a water bucket, light it again with flint and steel or a fire charge. On a hay bale, the smoke
 * rises much higher.
 * Models: assets/pronemod/models/block/campfire*.json, made by tools/campfiremodel.py.
 */
public class BlockCampfire extends BlockContainer {
    public static final PropertyDirection FACING = PropertyDirection.create("facing", EnumFacing.Plane.HORIZONTAL);
    public static final PropertyBool LIT = PropertyBool.create("lit");

    public BlockCampfire() {
        super(Material.wood);
        setHardness(2.0F);
        setStepSound(soundTypeWood);
        setBlockBounds(0.0F, 0.0F, 0.0F, 1.0F, 7.0F / 16.0F, 1.0F);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH).withProperty(LIT, true));
    }

    public static boolean isLit(IBlockState state) {
        return state.getBlock() instanceof BlockCampfire && state.getValue(LIT);
    }

    /** Hay underneath sends the smoke up high, like a signal fire. */
    public static boolean isSignalFire(World world, BlockPos pos) {
        return world.getBlockState(pos.down()).getBlock() == Blocks.hay_block;
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TileEntityCampfire();
    }

    // ---- placing, lighting, putting out ----------------------------------------------------------

    @Override
    public IBlockState onBlockPlaced(World world, BlockPos pos, EnumFacing facing, float hitX, float hitY, float hitZ,
                                     int meta, EntityLivingBase placer) {
        return getDefaultState().withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }

    @Override
    public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        if (!world.isRemote && placer instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) placer;
            player.triggerAchievement(ProneAchievements.gatherRound);
            if (isSignalFire(world, pos)) {
                player.triggerAchievement(ProneAchievements.smokeSignals);
            }
        }
    }

    @Override
    public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player,
                                    EnumFacing side, float hitX, float hitY, float hitZ) {
        ItemStack held = player.getHeldItem();
        if (held == null) {
            return false;
        }
        boolean lit = state.getValue(LIT);
        if (lit && held.getItem() instanceof ItemSpade) {
            if (!world.isRemote) {
                douse(world, pos, state);
                held.damageItem(1, player);
            }
            return true;
        }
        if (lit && held.getItem() == Items.water_bucket) {
            if (!world.isRemote) {
                douse(world, pos, state);
                if (!player.capabilities.isCreativeMode) {
                    player.inventory.setInventorySlotContents(player.inventory.currentItem, new ItemStack(Items.bucket));
                }
            }
            return true;
        }
        boolean igniter = held.getItem() == Items.flint_and_steel || held.getItem() == Items.fire_charge;
        if (lit && igniter) {
            return true; // already burning: don't let vanilla spend it on a fire that can't stay on top
        }
        if (!lit && igniter) {
            if (!world.isRemote) {
                boolean charge = held.getItem() == Items.fire_charge;
                world.setBlockState(pos, state.withProperty(LIT, true), 3);
                world.playSoundEffect(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                        charge ? "item.fireCharge.use" : "fire.ignite", 1.0F, world.rand.nextFloat() * 0.4F + 0.8F);
                if (charge) {
                    if (!player.capabilities.isCreativeMode) {
                        --held.stackSize;
                    }
                } else {
                    held.damageItem(1, player);
                }
                if (isSignalFire(world, pos)) {
                    player.triggerAchievement(ProneAchievements.smokeSignals);
                }
            }
            return true;
        }
        if (TileEntityCampfire.cookedResult(held) == null) {
            return false;
        }
        // Raw food: lay it on the fire. Always take the click, so the food isn't eaten raw by accident.
        TileEntity te = world.getTileEntity(pos);
        if (!(te instanceof TileEntityCampfire)) {
            return false;
        }
        TileEntityCampfire campfire = (TileEntityCampfire) te;
        if (!world.isRemote) {
            if (!lit) {
                ProneMod.status(player, "campfire.pronemod.out");
            } else if (campfire.addFood(held, player)) {
                if (!player.capabilities.isCreativeMode) {
                    --held.stackSize;
                }
            } else {
                ProneMod.status(player, "campfire.pronemod.full");
            }
        }
        return true;
    }

    /** Puts the fire out: a hiss, a puff of smoke, and whatever was cooking falls off uncooked. */
    private void douse(World world, BlockPos pos, IBlockState state) {
        world.setBlockState(pos, state.withProperty(LIT, false), 3);
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 0.4D;
        double z = pos.getZ() + 0.5D;
        world.playSoundEffect(x, y, z, "random.fizz", 0.6F, 2.6F + (world.rand.nextFloat() - world.rand.nextFloat()) * 0.8F);
        if (world instanceof WorldServer) {
            ((WorldServer) world).spawnParticle(EnumParticleTypes.SMOKE_LARGE, x, y, z, 12, 0.25D, 0.1D, 0.25D, 0.02D);
        }
        TileEntity te = world.getTileEntity(pos);
        if (te instanceof TileEntityCampfire) {
            ((TileEntityCampfire) te).dropAll();
        }
    }

    @Override
    public void breakBlock(World world, BlockPos pos, IBlockState state) {
        TileEntity te = world.getTileEntity(pos);
        if (te instanceof TileEntityCampfire) {
            ((TileEntityCampfire) te).dropAll();
        }
        super.breakBlock(world, pos, state);
    }

    /** Burns whatever stands in it (not items lying on it: that's where cooked food lands). */
    @Override
    public void onEntityCollidedWithBlock(World world, BlockPos pos, IBlockState state, Entity entity) {
        if (ProneConfig.campfireHurts && state.getValue(LIT) && entity instanceof EntityLivingBase
                && !entity.isImmuneToFire()) {
            entity.attackEntityFrom(DamageSource.inFire, 1.0F);
        }
    }

    // ---- looks ----------------------------------------------------------------------------------

    @Override
    public int getLightValue(IBlockAccess world, BlockPos pos) {
        IBlockState state = world.getBlockState(pos);
        if (state.getBlock() != this) {
            return state.getBlock().getLightValue(world, pos);
        }
        return state.getValue(LIT) ? 15 : 0;
    }

    @Override
    public int getRenderType() {
        return 3; // a normal JSON model (BlockContainer defaults to none)
    }

    @SideOnly(Side.CLIENT)
    @Override
    public EnumWorldBlockLayer getBlockLayer() {
        return EnumWorldBlockLayer.CUTOUT; // the flames have see-through gaps
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean isFullCube() {
        return false;
    }

    // ---- state <-> metadata (2 bits facing, 1 bit lit) -----------------------------------------

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState()
                .withProperty(FACING, EnumFacing.getHorizontal(meta & 3))
                .withProperty(LIT, (meta & 4) != 0);
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(FACING).getHorizontalIndex() | (state.getValue(LIT) ? 4 : 0);
    }

    @SuppressWarnings("rawtypes")
    @Override
    protected BlockState createBlockState() {
        return new BlockState(this, new IProperty[]{FACING, LIT});
    }
}
