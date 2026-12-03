package com.pronemod.mixin;

import com.pronemod.client.PoseRenderer;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.layers.LayerCape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A cape would hang straight into the ground while sitting or lying on your back, so hide it then. */
@Mixin(LayerCape.class)
public abstract class MixinLayerCape {
    @Inject(method = "doRenderLayer(Lnet/minecraft/client/entity/AbstractClientPlayer;FFFFFFF)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void pronemod$hideWhileSeated(AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                                          float partialTicks, float ageInTicks, float netHeadYaw,
                                          float headPitch, float scale, CallbackInfo ci) {
        if (PoseRenderer.hideCape(player)) {
            ci.cancel();
        }
    }
}
