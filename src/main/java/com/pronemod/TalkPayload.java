package com.pronemod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: I greeted (or antagonized) this villager. */
public record TalkPayload(int entityId, boolean antagonize) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<TalkPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "talk"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TalkPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TalkPayload::entityId,
            ByteBufCodecs.BOOL, TalkPayload::antagonize,
            TalkPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
