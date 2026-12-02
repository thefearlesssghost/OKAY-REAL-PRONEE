package com.pronemod.client;

import com.pronemod.EntitySeat;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ResourceLocation;

/** Seats are invisible: you only see the player sitting on them. */
public class RenderSeat extends Render<EntitySeat> {
    public RenderSeat(RenderManager manager) {
        super(manager);
    }

    @Override
    public boolean shouldRender(EntitySeat entity, ICamera camera, double camX, double camY, double camZ) {
        return false;
    }

    @Override
    public void doRender(EntitySeat entity, double x, double y, double z, float yaw, float partialTicks) {
    }

    @Override
    protected ResourceLocation getEntityTexture(EntitySeat entity) {
        return null;
    }
}
