package com.pronemod.mixin;

import com.pronemod.Pose;
import com.pronemod.client.PoseRenderer;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Re-poses the player model (and the armor on it) while it's being drawn in a pose. */
@Mixin(ModelBiped.class)
public abstract class MixinModelBiped {
    /** Vanilla never resets a few of the values we change, so undo them on the next normal render. */
    private boolean pronemod$posed;

    @Inject(method = "setRotationAngles", at = @At("RETURN"))
    private void pronemod$applyPose(float limbSwing, float limbSwingAmount, float ageInTicks,
                                    float netHeadYaw, float headPitch, float scale, Entity entity,
                                    CallbackInfo ci) {
        ModelBiped model = (ModelBiped) (Object) this;
        Pose pose = PoseRenderer.posing(entity);
        if (pose != null) {
            PoseRenderer.poseModel(model, pose, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
            pronemod$posed = true;
        } else if (pronemod$posed) {
            model.bipedHead.rotateAngleZ = 0.0F;
            model.bipedHead.rotationPointZ = 0.0F;
            model.bipedRightLeg.rotateAngleZ = 0.0F;
            model.bipedLeftLeg.rotateAngleZ = 0.0F;
            ModelBase.copyModelAngles(model.bipedHead, model.bipedHeadwear);
            pronemod$posed = false;
        }
    }
}
