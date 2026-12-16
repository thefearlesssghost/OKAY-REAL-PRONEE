package com.pronemod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.npc.Villager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Prone for Fabric 1.21.1: villager Greet and Antagonize. */
public class ProneMod implements ModInitializer {
    public static final String MOD_ID = "pronemod";
    public static final Logger LOG = LoggerFactory.getLogger("Prone");

    /** The cloaked dealer who turns up at the edge of villages at night. */
    public static final EntityType<ShadyVillager> SHADY = Registry.register(BuiltInRegistries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "shady_villager"),
            EntityType.Builder.of(ShadyVillager::new, MobCategory.MISC).sized(0.6F, 1.95F).clientTrackingRange(10)
                    .build("shady_villager"));

    @Override
    public void onInitialize() {
        ProneConfig.load();
        VillagerMemory.register();
        VillagerChat.load(LOG);
        VillagerChat.registerEvents();
        FabricDefaultAttributeRegistry.register(SHADY, Villager.createAttributes());
        ShadyDialogue.load(LOG);
        ShadyDeals.load(LOG);
        ShadySpawner.register();
        if (SelfTest.enabled()) {
            SelfTest.register();
        }
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) ->
                dispatcher.register(net.minecraft.commands.Commands.literal("prone")
                        .requires(src -> src.hasPermission(2))
                        .then(net.minecraft.commands.Commands.literal("reload").executes(ctx -> {
                            VillagerChat.load(LOG);
                            com.pronemod.dialogue.CustomBank c = VillagerChat.customReport();
                            String msg = c == null ? "Prone dialogue reloaded (your own files are switched off)."
                                    : "Prone dialogue reloaded: " + c.lines + " lines and " + c.scenarios
                                    + " scenarios from " + c.files + " of your files"
                                    + (c.report.isEmpty() ? "." : ", " + c.report.size() + " problems:");
                            ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(msg), false);
                            for (int i = 0; c != null && i < Math.min(8, c.report.size()); i++) {
                                String problem = c.report.get(i);
                                ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                                        " - " + problem), false);
                            }
                            return 1;
                        }))));

        // Villager talk shown as subtitles (or chat) on the client.
        PayloadTypeRegistry.playS2C().register(LinePayload.TYPE, LinePayload.CODEC);
        // Routes run a worker thread and keep per-world state: start clean each time a world opens.
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(
                server -> com.pronemod.events.RandomEvents.stop());
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register(
                (entity, world) -> com.pronemod.events.RandomEvents.onEntityLoad(entity));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(
                server -> {
                    com.pronemod.routes.VillagerRoutes.clear();
                    com.pronemod.events.RandomEvents.clear();
                });

        PayloadTypeRegistry.playC2S().register(TalkPayload.TYPE, TalkPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TalkPayload.TYPE, (payload, context) ->
                context.player().getServer().execute(() -> {
                    Entity target = context.player().level().getEntity(payload.entityId());
                    if (target instanceof Villager villager) {
                        VillagerChat.talk(context.player(), villager, payload.action());
                    }
                }));

        // The talk popup asks how the villager you're looking at feels about you.
        PayloadTypeRegistry.playC2S().register(MoodQueryPayload.TYPE, MoodQueryPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(MoodPayload.TYPE, MoodPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(MoodQueryPayload.TYPE, (payload, context) ->
                context.player().getServer().execute(() -> {
                    Entity target = context.player().level().getEntity(payload.entityId());
                    if (target instanceof Villager villager && context.player().distanceToSqr(villager) <= 100.0D) {
                        VillagerChat.sendMood(context.player(), villager);
                    }
                }));

        // The Shady Villager's deal screen.
        PayloadTypeRegistry.playS2C().register(ShadyOpenPayload.TYPE, ShadyOpenPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ShadyActPayload.TYPE, ShadyActPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ShadyActPayload.TYPE, (payload, context) ->
                context.player().getServer().execute(() -> {
                    Entity target = context.player().level().getEntity(payload.entityId());
                    if (target instanceof ShadyVillager shady) {
                        ShadyDeals.act(context.player(), shady, payload.index(), payload.kind());
                    }
                }));
    }
}
