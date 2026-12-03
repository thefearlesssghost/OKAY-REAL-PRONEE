package com.pronemod.client;

import com.pronemod.ProneMod;
import com.pronemod.ShadyVillager;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Draws the Shady Villager: the villager model in a hooded cloak, eyes covered. One skin per dealer type. */
public class ShadyRenderer extends MobRenderer<ShadyVillager, VillagerModel<ShadyVillager>> {
    private static final ResourceLocation[] TEXTURES = {
            ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "textures/entity/shady_villager.png"),
            ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "textures/entity/shady_villager_twitchy.png"),
            ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "textures/entity/shady_villager_showman.png")};

    public ShadyRenderer(EntityRendererProvider.Context context) {
        super(context, new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER)), 0.5F);
    }

    @Override
    public ResourceLocation getTextureLocation(ShadyVillager entity) {
        return TEXTURES[entity.dealerType()];
    }
}
