package com.pronemod;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import java.util.List;

/** A rasher of bacon. Cooked bacon finishes with a crunch, and can be added to a placed burger. */
public class ItemBacon extends ItemFood {
    private final boolean cooked;

    public ItemBacon(int hunger, float saturation, boolean cooked) {
        super(hunger, saturation, true);
        this.cooked = cooked;
    }

    @Override
    public ItemStack onItemUseFinish(ItemStack stack, World world, EntityPlayer player) {
        if (cooked && !world.isRemote) {
            world.playSoundAtEntity(player, ProneMod.MODID + ":food.crunch", 0.5F, 0.9F + world.rand.nextFloat() * 0.2F);
        }
        return super.onItemUseFinish(stack, world, player);
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        if (cooked) {
            tooltip.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("item.pronemod.cooked_bacon.tip"));
        }
    }
}
