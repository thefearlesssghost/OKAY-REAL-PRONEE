package com.pronemod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: this villager's mood toward you (friendly, neutral, annoyed, furious). */
public record MoodPayload(int entityId, String mood) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MoodPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "mood"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MoodPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, MoodPayload::entityId,
            ByteBufCodecs.STRING_UTF8, MoodPayload::mood,
            MoodPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
