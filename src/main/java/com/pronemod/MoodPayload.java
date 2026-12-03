package com.pronemod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server to client, for the talk popup: this villager's mood toward you (friendly, neutral, annoyed, furious),
 * its personality, and whether you're in a conversation (TALKING) or it has stopped talking to you (IGNORING).
 */
public record MoodPayload(int entityId, String mood, String personality, int state) implements CustomPacketPayload {
    public static final int IDLE = 0;
    public static final int TALKING = 1;
    public static final int IGNORING = 2;
    /** Not talking right now, but the goodbye window (a minute or two after you started) is still open. */
    public static final int WINDOW = 3;

    public static final CustomPacketPayload.Type<MoodPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "mood"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MoodPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, MoodPayload::entityId,
            ByteBufCodecs.STRING_UTF8, MoodPayload::mood,
            ByteBufCodecs.STRING_UTF8, MoodPayload::personality,
            ByteBufCodecs.VAR_INT, MoodPayload::state,
            MoodPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
