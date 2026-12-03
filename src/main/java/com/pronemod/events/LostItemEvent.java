package com.pronemod.events;

import com.pronemod.TalkPayload;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * "Hey, I lost my pocket watch. Could you find it and bring it to me?" The item is hidden (glowing) somewhere
 * nearby; bring it back, greet them with it in your hand, and they pay you in emeralds. It's gone if nobody
 * brings it in fifteen minutes.
 */
public final class LostItemEvent extends RandomEvent {
    private static final String KEY = "prone_lost";
    private static final Object[][] ITEMS = {
            {Items.CLOCK, "Pocket Watch"},
            {Items.SPYGLASS, "Little Spyglass"},
            {Items.COMPASS, "Old Compass"},
            {Items.BELL, "Brass Bell"},
            {Items.GOLDEN_CARROT, "Lucky Carrot"},
            {Items.NAME_TAG, "Pet's Name Tag"},
            {Items.LEAD, "Favorite Leash"},
            {Items.BRUSH, "Good Brush"},
            {Items.FLOWER_POT, "Heirloom Flower Pot"},
    };
    private static final String[] COMPASS = {"east", "southeast", "south", "southwest", "west", "northwest", "north",
            "northeast"};

    private final String id = UUID.randomUUID().toString();
    private final String itemName;
    private final String where;
    private UUID itemEntity;
    private long nextAsk;
    private boolean asked;

    private LostItemEvent(Villager v, long now, String itemName, String where, UUID itemEntity) {
        super(v, now, 18000L);
        this.itemName = itemName;
        this.where = where;
        this.itemEntity = itemEntity;
        this.nextAsk = now + 40L;
    }

    /** Hides the item somewhere near the villager; null if there's nowhere to put it. */
    static LostItemEvent create(ServerLevel level, Villager v, long now) {
        Object[] pick = ITEMS[RAND.nextInt(ITEMS.length)];
        String name = (String) pick[1];
        BlockPos spot = null;
        for (int tries = 0; tries < 16 && spot == null; tries++) {
            double angle = RAND.nextDouble() * Math.PI * 2.0D;
            double dist = 14.0D + RAND.nextDouble() * 24.0D;
            int x = (int) Math.floor(v.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(v.getZ() + Math.sin(angle) * dist);
            BlockPos probe = new BlockPos(x, v.getBlockY(), z);
            if (!level.hasChunkAt(probe)) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos at = new BlockPos(x, y, z);
            if (level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)
                    && level.getFluidState(at).isEmpty() && level.getBlockState(at).isAir()) {
                spot = at;
            }
        }
        if (spot == null) {
            return null;
        }
        LostItemEvent ev = new LostItemEvent(v, now, name, hint(v, spot), null);
        ItemStack stack = new ItemStack((Item) pick[0]);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        CompoundTag tag = new CompoundTag();
        tag.putString(KEY, ev.id);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        ItemEntity drop = new ItemEntity(level, spot.getX() + 0.5D, spot.getY() + 0.2D, spot.getZ() + 0.5D, stack);
        drop.setUnlimitedLifetime();
        drop.setGlowingTag(true);
        drop.setDeltaMovement(0.0D, 0.0D, 0.0D);
        level.addFreshEntity(drop);
        ev.itemEntity = drop.getUUID();
        return ev;
    }

    private static String hint(Villager v, BlockPos spot) {
        double dx = spot.getX() + 0.5D - v.getX();
        double dz = spot.getZ() + 0.5D - v.getZ();
        double deg = Math.toDegrees(Math.atan2(dz, dx));
        int idx = Math.floorMod(Math.round((float) (deg / 45.0D)), 8);
        long blocks = Math.round(Math.sqrt(dx * dx + dz * dz) / 5.0D) * 5L;
        return "somewhere " + COMPASS[idx] + " of here, about " + Math.max(10L, blocks) + " blocks off";
    }

    @Override
    public String id() {
        return "lost";
    }

    @Override
    protected void tick(ServerLevel level, long now) {
        ServerPlayer near = nearest(level, 12.0D);
        if (near == null) {
            return;
        }
        stay();
        villager.getLookControl().setLookAt(near, 30.0F, 30.0F);
        if (!asked && now >= nextAsk) {
            asked = true;
            murmur(near, "lost_ask", subs());
        }
    }

    private Map<String, String> subs() {
        return Map.of("item", "my " + itemName, "where", where);
    }

    private boolean isTheItem(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && id.equals(data.copyTag().getString(KEY));
    }

    @Override
    protected boolean onTalk(ServerPlayer player, int action, long now) {
        if (action == TalkPayload.ANTAGONIZE) {
            say(player, "lost_rude", subs(), 25);
            favor(player, -1);
            return true;
        }
        if (action == TalkPayload.GOODBYE) {
            say(player, "lost_bye", subs(), 25);
            return true;
        }
        ItemStack held = player.getMainHandItem();
        if (isTheItem(held)) {
            held.shrink(1);
            ItemStack pay = new ItemStack(Items.EMERALD, 3 + RAND.nextInt(3));
            if (!player.addItem(pay) && !pay.isEmpty()) {
                player.drop(pay, false);
            }
            say(player, "lost_thanks", subs(), 25);
            favor(player, 5);
            finish();
            return true;
        }
        say(player, asked ? "lost_wait" : "lost_ask", subs(), 25);
        asked = true;
        return true;
    }

    @Override
    protected void timeUp(ServerLevel level, long now) {
        ServerPlayer near = nearest(level, 20.0D);
        if (near != null) {
            murmur(near, "lost_giveup", subs());
        }
    }

    @Override
    protected void cleanup(ServerLevel level) {
        if (itemEntity != null && level.getEntity(itemEntity) instanceof ItemEntity ie) {
            ie.discard();
        }
    }
}
