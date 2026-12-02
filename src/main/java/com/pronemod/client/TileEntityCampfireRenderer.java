package com.pronemod.client;

import com.pronemod.TileEntityCampfire;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.item.ItemStack;

/** Draws the food lying on the campfire's logs, each piece turned a little differently. */
public class TileEntityCampfireRenderer extends TileEntitySpecialRenderer<TileEntityCampfire> {
    /** Each slot's turn on the log, so the four pieces don't look stamped out. */
    private static final float[] SLOT_ANGLE = {8.0F, -12.0F, 4.0F, -6.0F};

    @Override
    public void renderTileEntityAt(TileEntityCampfire te, double x, double y, double z, float partialTicks,
                                   int destroyStage) {
        if (!te.hasFood()) {
            return;
        }
        int turns = te.quarterTurns();
        // Item lighting and the block's light level are already set up by the game for this pass
        for (int i = 0; i < TileEntityCampfire.SLOTS; i++) {
            ItemStack stack = te.getFood(i);
            if (stack == null) {
                continue;
            }
            float[] p = te.slotPos(i);
            GlStateManager.pushMatrix();
            GlStateManager.translate(x + p[0], y + TileEntityCampfire.GRILL_Y + 0.02D, z + p[1]);
            // Along the top logs (which run east-west on a campfire facing north), then lying flat
            GlStateManager.rotate(-90.0F * turns + SLOT_ANGLE[i], 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(90.0F, 1.0F, 0.0F, 0.0F);
            GlStateManager.scale(0.375F, 0.375F, 0.375F);
            Minecraft.getMinecraft().getRenderItem().renderItem(stack, ItemCameraTransforms.TransformType.FIXED);
            GlStateManager.popMatrix();
        }
    }
}
