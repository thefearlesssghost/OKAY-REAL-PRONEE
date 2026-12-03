package com.pronemod;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import java.util.List;

/**
 * A roasted marshmallow, still on its stick: golden brown (a good snack and a short burst of speed) or
 * burnt (barely worth it). You get the stick back once it's eaten.
 */
public class ItemRoastedMarshmallow extends ItemFood {
    private final boolean golden;

    public ItemRoastedMarshmallow(int hunger, float saturation, boolean golden) {
        super(hunger, saturation, false);
        this.golden = golden;
        setMaxStackSize(16);
        if (golden) {
            setPotionEffect(Potion.moveSpeed.id, 20, 0, 1.0F);
        }
    }

    /** Eats quickly: it's one bite. */
    @Override
    public int getMaxItemUseDuration(ItemStack stack) {
        return 20;
    }

    @Override
    public ItemStack onItemUseFinish(ItemStack stack, World world, EntityPlayer player) {
        ItemStack left = super.onItemUseFinish(stack, world, player);
        if (player.capabilities.isCreativeMode) {
            return left;
        }
        if (left == null || left.stackSize <= 0) {
            return new ItemStack(Items.stick);
        }
        // (Clients finish eating too, to show it; only the server hands out the stick)
        if (!world.isRemote && !player.inventory.addItemStackToInventory(new ItemStack(Items.stick))) {
            player.dropPlayerItemWithRandomChoice(new ItemStack(Items.stick), false);
        }
        return left;
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        String key = golden ? "item.pronemod.marshmallow_golden.tip" : "item.pronemod.marshmallow_burnt.tip";
        tooltip.add((golden ? EnumChatFormatting.GOLD : EnumChatFormatting.GRAY) + StatCollector.translateToLocal(key));
    }
}
