package com.pronemod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: I greeted, antagonized or said goodbye to this villager. */
public record TalkPayload(int entityId, int action) implements CustomPacketPayload {
    public static final int GREET = 0;
    public static final int ANTAGONIZE = 1;
    public static final int GOODBYE = 2;

    public static final CustomPacketPayload.Type<TalkPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "talk"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TalkPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TalkPayload::entityId,
            ByteBufCodecs.VAR_INT, TalkPayload::action,
            TalkPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
