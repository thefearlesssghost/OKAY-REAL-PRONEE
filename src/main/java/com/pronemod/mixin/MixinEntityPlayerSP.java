package com.pronemod.mixin;

import com.pronemod.PoseState;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla shoves the client player out of any space less than 2 blocks tall, which would stop you
 * crawling into a 1-block gap (or sitting under a low roof). In a lowered pose a space only needs to be
 * open at body height.
 */
@Mixin(EntityPlayerSP.class)
public abstract class MixinEntityPlayerSP {
    @Inject(method = "pushOutOfBlocks", at = @At("HEAD"), cancellable = true)
    private void pronemod$allowLowSpaces(double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        EntityPlayerSP self = (EntityPlayerSP) (Object) this;
        if (PoseState.poseOf(self).isLowered()) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!self.worldObj.getBlockState(pos).getBlock().isNormalCube()) {
                cir.setReturnValue(false);
            }
        }
    }
}
