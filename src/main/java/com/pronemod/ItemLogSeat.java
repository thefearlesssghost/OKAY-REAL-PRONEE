package com.pronemod;

import net.minecraft.block.Block;
import net.minecraft.block.BlockPlanks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;

/** The item form of a log bench: one per wood type, by damage value. */
public class ItemLogSeat extends ItemBlock {
    public ItemLogSeat(Block block) {
        super(block);
        setMaxDamage(0);
        setHasSubtypes(true);
    }

    @Override
    public int getMetadata(int damage) {
        return damage & 7;
    }

    /** tile.pronemod.log_seat.oak, tile.pronemod.log_seat.dark_oak... */
    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return super.getUnlocalizedName() + "." + BlockPlanks.EnumType.byMetadata(stack.getMetadata() & 7).getName();
    }
}
