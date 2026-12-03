package com.pronemod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Prone for Fabric 1.21.1: villager Greet and Antagonize. */
public class ProneMod implements ModInitializer {
    public static final String MOD_ID = "pronemod";
    public static final Logger LOG = LoggerFactory.getLogger("Prone");

    @Override
    public void onInitialize() {
        VillagerMemory.register();
        VillagerChat.load(LOG);
        VillagerChat.registerEvents();

        PayloadTypeRegistry.playC2S().register(TalkPayload.TYPE, TalkPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TalkPayload.TYPE, (payload, context) ->
                context.player().getServer().execute(() -> {
                    Entity target = context.player().level().getEntity(payload.entityId());
                    if (target instanceof Villager villager) {
                        VillagerChat.talk(context.player(), villager, payload.antagonize());
                    }
                }));

        // The talk popup asks how the villager you're looking at feels about you.
        PayloadTypeRegistry.playC2S().register(MoodQueryPayload.TYPE, MoodQueryPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(MoodPayload.TYPE, MoodPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(MoodQueryPayload.TYPE, (payload, context) ->
                context.player().getServer().execute(() -> {
                    Entity target = context.player().level().getEntity(payload.entityId());
                    if (target instanceof Villager villager && context.player().distanceToSqr(villager) <= 100.0D) {
                        String mood = VillagerMemory.get(villager)
                                .moodToward(context.player(), context.player().level().getGameTime());
                        ServerPlayNetworking.send(context.player(), new MoodPayload(payload.entityId(), mood));
                    }
                }));
    }
}
