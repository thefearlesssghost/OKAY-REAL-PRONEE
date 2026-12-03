package com.pronemod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Server to client: open (or refresh) the Shady Villager's deal screen. */
public record ShadyOpenPayload(int entityId, int shadiness, int dealer, String line, List<Entry> offers)
        implements CustomPacketPayload {

    /** haggle: 0 = you can try, 1 = already tried, 2 = already as cheap as it gets. */
    public record Entry(ItemStack item, ItemStack price, int stock, int haggle) {
    }

    public static final CustomPacketPayload.Type<ShadyOpenPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "shady_open"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShadyOpenPayload> CODEC =
            StreamCodec.of(ShadyOpenPayload::write, ShadyOpenPayload::read);

    private static void write(RegistryFriendlyByteBuf buf, ShadyOpenPayload p) {
        buf.writeVarInt(p.entityId);
        buf.writeVarInt(p.shadiness);
        buf.writeVarInt(p.dealer);
        buf.writeUtf(p.line, 600);
        buf.writeVarInt(p.offers.size());
        for (Entry e : p.offers) {
            ItemStack.STREAM_CODEC.encode(buf, e.item);
            ItemStack.STREAM_CODEC.encode(buf, e.price);
            buf.writeVarInt(e.stock);
            buf.writeVarInt(e.haggle);
        }
    }

    private static ShadyOpenPayload read(RegistryFriendlyByteBuf buf) {
        int id = buf.readVarInt();
        int shadiness = buf.readVarInt();
        int dealer = buf.readVarInt();
        String line = buf.readUtf(600);
        int n = buf.readVarInt();
        List<Entry> offers = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ItemStack item = ItemStack.STREAM_CODEC.decode(buf);
            ItemStack price = ItemStack.STREAM_CODEC.decode(buf);
            offers.add(new Entry(item, price, buf.readVarInt(), buf.readVarInt()));
        }
        return new ShadyOpenPayload(id, shadiness, dealer, line, offers);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
