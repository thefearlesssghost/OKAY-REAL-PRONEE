package com.pronemod.mixin;

import com.pronemod.client.PoseRenderer;
import net.minecraft.client.renderer.entity.layers.LayerArrow;
import net.minecraft.client.renderer.entity.layers.LayerHeldItem;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While prone, sitting or lying, a held item (a sword, say) would stick into the ground or your head,
 * and arrows stuck in your back would go through the floor. Skip drawing those until you get up.
 */
@Mixin({LayerHeldItem.class, LayerArrow.class})
public abstract class MixinLayerHeldItem {
    @Inject(method = "doRenderLayer(Lnet/minecraft/entity/EntityLivingBase;FFFFFFF)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void pronemod$hideWhilePosed(EntityLivingBase entity, float limbSwing, float limbSwingAmount,
                                         float partialTicks, float ageInTicks, float netHeadYaw,
                                         float headPitch, float scale, CallbackInfo ci) {
        if (PoseRenderer.hideExtras(entity)) {
            ci.cancel();
        }
    }
}
