package com.pronemod;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import java.util.List;

/**
 * A burger: eat it from your hand as usual, or sneak + right-click a block to set it down.
 * Right-clicking a burger that's already down stacks this one on top (see BlockBurger).
 */
public class ItemBurger extends ItemFood {
    private final Block placed;
    public final boolean hasBacon;

    public ItemBurger(Block placed, int hunger, float saturation, boolean hasBacon) {
        super(hunger, saturation, false);
        this.placed = placed;
        this.hasBacon = hasBacon;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, BlockPos pos, EnumFacing side,
                             float hitX, float hitY, float hitZ) {
        // Without sneaking, right-click carries on as normal and you eat it
        if (!player.isSneaking()) {
            return false;
        }
        if (!world.getBlockState(pos).getBlock().isReplaceable(world, pos)) {
            pos = pos.offset(side);
        }
        if (stack.stackSize == 0 || !player.canPlayerEdit(pos, side, stack)
                || !world.canBlockBePlaced(placed, pos, false, side, null, stack)) {
            return false;
        }
        IBlockState state = placed.onBlockPlaced(world, pos, side, hitX, hitY, hitZ, 0, player);
        if (world.setBlockState(pos, state, 3)) {
            world.playSoundEffect(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                    placed.stepSound.getPlaceSound(),
                    (placed.stepSound.getVolume() + 1.0F) / 2.0F, placed.stepSound.getFrequency() * 0.8F);
            if (!player.capabilities.isCreativeMode) {
                --stack.stackSize;
            }
            if (!world.isRemote) {
                player.triggerAchievement(ProneAchievements.orderUp);
            }
        }
        return true;
    }

    @Override
    public ItemStack onItemUseFinish(ItemStack stack, World world, EntityPlayer player) {
        if (hasBacon && !world.isRemote) {
            world.playSoundAtEntity(player, ProneMod.MODID + ":food.crunch", 0.5F, 0.9F + world.rand.nextFloat() * 0.2F);
        }
        return super.onItemUseFinish(stack, world, player);
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        tooltip.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("item.pronemod.burger.place"));
        tooltip.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("item.pronemod.burger.stack"));
    }
}
