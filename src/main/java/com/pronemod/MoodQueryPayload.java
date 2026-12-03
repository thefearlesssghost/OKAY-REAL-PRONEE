package com.pronemod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: how does this villager feel about me? (for the talk popup) */
public record MoodQueryPayload(int entityId) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MoodQueryPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "mood_query"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MoodQueryPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, MoodQueryPayload::entityId,
            MoodQueryPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
