package com.pronemod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: something you did on the Shady Villager's deal screen. */
public record ShadyActPayload(int entityId, int index, int kind) implements CustomPacketPayload {
    public static final int BUY = 0;
    public static final int HAGGLE = 1;
    public static final int ASK = 2;

    public static final CustomPacketPayload.Type<ShadyActPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "shady_act"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShadyActPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ShadyActPayload::entityId,
            ByteBufCodecs.VAR_INT, ShadyActPayload::index,
            ByteBufCodecs.VAR_INT, ShadyActPayload::kind,
            ShadyActPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
