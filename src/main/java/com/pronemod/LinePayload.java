package com.pronemod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server to client: someone said something (a villager, or you). The client shows it as a subtitle at the bottom
 * of the screen, in chat, or both, as you've set it. Clients without the mod get a plain chat line instead.
 */
public record LinePayload(int entityId, String name, int color, String text, int flags) implements CustomPacketPayload {
    /** Said among villagers; you only overheard it. */
    public static final int OVERHEARD = 1;
    /** A line you said. */
    public static final int PLAYER = 2;
    /** Said crossly (an annoyed villager, a comeback to an insult). */
    public static final int CROSS = 4;
    /** Said warmly. */
    public static final int WARM = 8;

    public static final CustomPacketPayload.Type<LinePayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "line"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LinePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, LinePayload::entityId,
            ByteBufCodecs.STRING_UTF8, LinePayload::name,
            ByteBufCodecs.INT, LinePayload::color,
            ByteBufCodecs.STRING_UTF8, LinePayload::text,
            ByteBufCodecs.VAR_INT, LinePayload::flags,
            LinePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
