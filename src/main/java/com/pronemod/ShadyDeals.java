package com.pronemod;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.slf4j.Logger;

/**
 * The Shady Villager's deals (shady_deals.txt) and everything that happens on his deal screen.
 *
 * Each dealer rolls a shadiness (1 to 5) and a seed; his stock is generated from those, so it never needs saving.
 * The better the stuff, the shadier the dealer has to be, and the more likely there's a catch (worn out, cursed,
 * not what it says on the box). What the screen shows is the pitch, not the truth: you find out after you buy.
 */
public final class ShadyDeals {
    public static final class Deal {
        /** Names this deal in shady_items.txt: its box name (or item) in lowercase letters and dashes. */
        public final String key;
        public final int tier;
        final String resultId;
        final int resultCount;
        final String priceId;
        final int priceCount;
        final Map<String, String> flags;
        final List<String> pitches;
        final List<String> solds;

        Deal(String key, int tier, String resultId, int resultCount, String priceId, int priceCount, Map<String, String> flags,
             List<String> pitches, List<String> solds) {
            this.key = key;
            this.tier = tier;
            this.resultId = resultId;
            this.resultCount = resultCount;
            this.priceId = priceId;
            this.priceCount = priceCount;
            this.flags = flags;
            this.pitches = pitches;
            this.solds = solds;
        }
    }

    /** One thing for sale from one dealer. */
    public static final class Offer {
        public final Deal deal;
        public final int price;
        public final int stock;

        Offer(Deal deal, int price, int stock) {
            this.deal = deal;
            this.price = price;
            this.stock = stock;
        }
    }

    private static final List<Deal> DEALS = new ArrayList<>();
    private static final Random RAND = new Random();
    private static final Pattern ITEM_COUNT = Pattern.compile("^(\\S+)(?:\\s+x(\\d+))?$");
    private static final String[] LOW = {"minecraft:iron_ingot x3", "minecraft:bread x6", "minecraft:gold_ingot x2",
            "minecraft:string x8", "minecraft:bone x6", "minecraft:apple x4", "minecraft:coal x10",
            "minecraft:lapis_lazuli x6", "minecraft:redstone x8", "minecraft:leather x4", "minecraft:cobweb x2",
            "minecraft:emerald x1", "minecraft:dirt x1"};
    private static final String[] HIGH = {"minecraft:diamond x2", "minecraft:emerald x6", "minecraft:golden_apple x1",
            "minecraft:ender_pearl x2", "minecraft:experience_bottle x6", "minecraft:netherite_scrap x1",
            "minecraft:gold_block x1", "minecraft:iron_block x2", "minecraft:diamond x1", "minecraft:dirt x1"};

    private ShadyDeals() {
    }

    public static void load(Logger log) {
        DEALS.clear();
        try (InputStream in = ShadyDeals.class.getResourceAsStream("/assets/pronemod/dialogue/shady_deals.txt")) {
            if (in == null) {
                log.error("Couldn't find shady_deals.txt");
                return;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            Set<String> keys = new HashSet<>();
            String row;
            while ((row = r.readLine()) != null) {
                row = row.trim();
                if (row.isEmpty() || row.startsWith("#") || !row.startsWith("deal")) {
                    continue;
                }
                String[] f = row.split("\\|", -1);
                if (f.length < 7) {
                    log.warn("Shady deal needs 7 fields: " + row);
                    continue;
                }
                Matcher res = ITEM_COUNT.matcher(f[2].trim());
                Matcher price = ITEM_COUNT.matcher(f[3].trim());
                if (!res.matches() || !price.matches()) {
                    log.warn("Shady deal item not understood: " + row);
                    continue;
                }
                Map<String, String> flags = new HashMap<>();
                for (String flag : f[4].split(";")) {
                    int eq = flag.indexOf('=');
                    if (eq > 0) {
                        flags.put(flag.substring(0, eq).trim(), flag.substring(eq + 1).trim());
                    } else if (!flag.trim().isEmpty()) {
                        flags.put(flag.trim(), "");
                    }
                }
                String base = flags.containsKey("name") ? flags.get("name") : res.group(1).substring(res.group(1).indexOf(':') + 1);
                String slug = base.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
                String key = slug;
                for (int n = 2; keys.contains(key); n++) {
                    key = slug + "-" + n;
                }
                keys.add(key);
                DEALS.add(new Deal(key, Integer.parseInt(f[1].trim()), res.group(1),
                        res.group(2) == null ? 1 : Integer.parseInt(res.group(2)),
                        price.group(1), price.group(2) == null ? 1 : Integer.parseInt(price.group(2)), flags,
                        split(f[5]), split(f[6])));
            }
            log.info("Loaded " + DEALS.size() + " shady deals");
        } catch (Exception e) {
            log.error("Couldn't read shady_deals.txt", e);
        }
        loadItemChats(log);
    }

    // ---- talking about what you just bought ----------------------------------------------------------

    /** What's written on an item bought from him: its deal, and how far each chain of follow-ups has got. */
    private static final String TAG_DEAL = "pronemod_deal";
    private static final String TAG_GREETS = "pronemod_g";
    private static final String TAG_INSULTS = "pronemod_a";

    /** deal key -> "g" (friendly) or "a" (accusing) -> the chain of [what you say, what he answers]. */
    private static final Map<String, Map<String, List<String[]>>> ITEM_CHATS = new HashMap<>();

    private static void loadItemChats(Logger log) {
        ITEM_CHATS.clear();
        try (InputStream in = ShadyDeals.class.getResourceAsStream("/assets/pronemod/dialogue/shady_items.txt")) {
            if (in == null) {
                log.warn("Couldn't find shady_items.txt; the shady guy won't chat about what you buy");
                return;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String row;
            int count = 0;
            while ((row = r.readLine()) != null) {
                row = row.trim();
                if (row.isEmpty() || row.startsWith("#")) {
                    continue;
                }
                String[] f = row.split("\\|", -1);
                if (f.length != 4 || !(f[1].trim().equals("g") || f[1].trim().equals("a"))
                        || f[2].trim().isEmpty() || f[3].trim().isEmpty()) {
                    log.warn("Shady item chat not understood: " + row);
                    continue;
                }
                ITEM_CHATS.computeIfAbsent(f[0].trim(), k -> new HashMap<>())
                        .computeIfAbsent(f[1].trim(), k -> new ArrayList<>())
                        .add(new String[] {f[2].trim(), f[3].trim()});
                count++;
            }
            for (String key : ITEM_CHATS.keySet()) {
                if (DEALS.stream().noneMatch(d -> d.key.equals(key))) {
                    log.warn("Shady item chat for a deal that doesn't exist: " + key);
                }
            }
            for (Deal d : DEALS) {
                if (!ITEM_CHATS.containsKey(d.key)) {
                    log.warn("Shady deal with no item chat: " + d.key);
                }
            }
            log.info("Loaded " + count + " shady item chat lines");
        } catch (Exception e) {
            log.error("Couldn't read shady_items.txt", e);
        }
    }

    /** The item in your hands that you bought from him (main hand first), or empty. */
    private static ItemStack boughtItem(ServerPlayer player) {
        for (ItemStack held : new ItemStack[] {player.getMainHandItem(), player.getOffhandItem()}) {
            CustomData data = held.get(DataComponents.CUSTOM_DATA);
            if (!held.isEmpty() && data != null && data.copyTag().contains(TAG_DEAL)) {
                return held;
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * Greet or Antagonize him while holding something you bought from him: you say something about that item, and
     * he answers it. Each side is a chain (the 1st greet gets the 1st pair, the next greet the 2nd...), and the
     * progress is written on the item itself, so it follows the item. Insulting him over a purchase costs nothing:
     * it's part of the deal. Returns false when the normal conversation should run.
     */
    static boolean followUp(ServerPlayer player, ShadyVillager shady, int action) {
        if (action != TalkPayload.GREET && action != TalkPayload.ANTAGONIZE) {
            return false;
        }
        ItemStack held = boughtItem(player);
        if (held.isEmpty()) {
            return false;
        }
        String mood = moodOf(player, shady);
        if (mood.equals("annoyed") || mood.equals("furious")) {
            return false;
        }
        boolean insult = action == TalkPayload.ANTAGONIZE;
        String field = insult ? TAG_INSULTS : TAG_GREETS;
        CompoundTag tag = held.get(DataComponents.CUSTOM_DATA).copyTag();
        Map<String, List<String[]>> chats = ITEM_CHATS.get(tag.getString(TAG_DEAL));
        List<String[]> chain = chats == null ? null : chats.get(insult ? "a" : "g");
        int step = tag.getInt(field);
        if (chain == null || step >= chain.size()) {
            return false;
        }
        String[] pair = chain.get(step);
        CustomData.update(DataComponents.CUSTOM_DATA, held, t -> t.putInt(field, step + 1));
        String name = player.getName().getString();
        VillagerChat.playerSay(player, pair[0].replace("{player}", name));
        VillagerChat.queueSay(shady, player, pair[1].replace("{player}", name), mood, insult);
        return true;
    }

    private static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        for (String s : text.split("~")) {
            if (!s.trim().isEmpty()) {
                out.add(s.trim());
            }
        }
        return out;
    }

    // ---- who he is and what he has ---------------------------------------------------------------

    /** 1 mildly suspicious ... 5 wanted in several villages. */
    public static int rollShadiness(Random r) {
        int n = r.nextInt(100);
        return n < 22 ? 1 : n < 52 ? 2 : n < 78 ? 3 : n < 94 ? 4 : 5;
    }

    public static List<Offer> generate(long seed, int shadiness) {
        Random r = new Random(seed);
        List<Deal> pool = new ArrayList<>();
        for (Deal d : DEALS) {
            if (d.tier <= shadiness) {
                pool.add(d);
            }
        }
        int want = Math.min(shadiness >= 4 ? 6 : 5, pool.size());
        List<Deal> chosen = new ArrayList<>();
        // One headline deal for his shadiness level, then a mix weighted toward the good stuff.
        List<Deal> top = new ArrayList<>();
        for (Deal d : pool) {
            if (d.tier >= shadiness - 1) {
                top.add(d);
            }
        }
        if (!top.isEmpty()) {
            Deal d = top.get(r.nextInt(top.size()));
            chosen.add(d);
            pool.remove(d);
        }
        while (chosen.size() < want && !pool.isEmpty()) {
            int total = 0;
            for (Deal d : pool) {
                total += d.tier >= shadiness - 1 ? 3 : 1;
            }
            int roll = r.nextInt(total);
            for (Deal d : pool) {
                roll -= d.tier >= shadiness - 1 ? 3 : 1;
                if (roll < 0) {
                    chosen.add(d);
                    pool.remove(d);
                    break;
                }
            }
        }
        chosen.sort((a, b) -> Integer.compare(a.tier, b.tier));
        List<Offer> out = new ArrayList<>();
        for (Deal d : chosen) {
            int price = d.priceCount;
            if (shadiness >= 3 && d.tier >= 3 && r.nextInt(6) == 0) {
                price = 1; // an absolute steal (there's a catch)
            } else if (r.nextInt(3) == 0) {
                price += r.nextBoolean() ? 1 : -1;
            }
            out.add(new Offer(d, Math.max(1, price), d.tier <= 2 ? 2 : 1));
        }
        return out;
    }

    // ---- items --------------------------------------------------------------------------------------

    private static Item item(String id) {
        Optional<Item> found = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id));
        return found.orElse(Items.DIRT);
    }

    private static Component named(String name) {
        return Component.literal(name).withStyle(style -> style.withItalic(false));
    }

    private static ItemStack parse(String spec) {
        Matcher m = ITEM_COUNT.matcher(spec);
        if (!m.matches()) {
            return new ItemStack(Items.DIRT);
        }
        return new ItemStack(item(m.group(1)), m.group(2) == null ? 1 : Integer.parseInt(m.group(2)));
    }

    /** What the screen shows: the label on the box. No wear, no curses, no surprises. */
    static ItemStack preview(Deal d) {
        Item base = item(d.resultId);
        if (d.flags.containsKey("map")) {
            base = Items.MAP;
        } else if (d.flags.containsKey("mystery")) {
            base = d.flags.get("mystery").equals("high") ? Items.ENDER_CHEST : Items.BARREL;
        }
        ItemStack s = new ItemStack(base, d.resultCount);
        if (d.flags.containsKey("name")) {
            s.set(DataComponents.CUSTOM_NAME, named(d.flags.get("name")));
        }
        return s;
    }

    /** What you actually get. */
    static ItemStack build(ServerPlayer player, Deal d) {
        ServerLevel level = (ServerLevel) player.level();
        if (d.flags.containsKey("mystery")) {
            String[] pool = d.flags.get("mystery").equals("high") ? HIGH : LOW;
            return parse(pool[RAND.nextInt(pool.length)]);
        }
        if (d.flags.containsKey("map")) {
            return map(level, player, d);
        }
        ItemStack s = new ItemStack(item(d.resultId), d.resultCount);
        if (d.flags.containsKey("name")) {
            s.set(DataComponents.CUSTOM_NAME, named(d.flags.get("name")));
        }
        if (d.flags.containsKey("damage") && s.isDamageableItem()) {
            double frac = Double.parseDouble(d.flags.get("damage"));
            s.setDamageValue(Math.min(s.getMaxDamage() - 1, (int) (s.getMaxDamage() * frac)));
        }
        if (d.flags.containsKey("enchant")) {
            for (String e : d.flags.get("enchant").split("\\+")) {
                int at = e.lastIndexOf('@');
                String id = at > 0 ? e.substring(0, at) : e;
                int lvl = at > 0 ? Integer.parseInt(e.substring(at + 1)) : 1;
                ResourceKey<Enchantment> key = ResourceKey.create(Registries.ENCHANTMENT, ResourceLocation.parse(id));
                level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
                        .ifPresent(holder -> s.enchant(holder, lvl));
            }
        }
        return s;
    }

    /** "treasure" finds buried treasure if any is near; otherwise (and for "fake") it's an X in the middle of nowhere. */
    private static ItemStack map(ServerLevel level, ServerPlayer player, Deal d) {
        BlockPos target = null;
        if (d.flags.get("map").equals("treasure")) {
            target = level.findNearestMapStructure(StructureTags.ON_TREASURE_MAPS, player.blockPosition(), 64, false);
        }
        if (target == null) {
            double angle = RAND.nextDouble() * Math.PI * 2.0D;
            double dist = 120 + RAND.nextInt(220);
            target = BlockPos.containing(player.getX() + Math.cos(angle) * dist, 64,
                    player.getZ() + Math.sin(angle) * dist);
        }
        ItemStack map = MapItem.create(level, target.getX(), target.getZ(), (byte) 2, true, true);
        MapItem.renderBiomePreviewMap(level, map);
        MapItemSavedData.addTargetDecoration(map, target, "+", MapDecorationTypes.RED_X);
        map.set(DataComponents.CUSTOM_NAME, named(d.flags.getOrDefault("name", "Treasure Map")));
        return map;
    }

    // ---- the screen ---------------------------------------------------------------------------------

    private static int priceOf(ShadyVillager shady, int i, String mood) {
        int p = shady.offers().get(i).price;
        int h = shady.haggle[i];
        if (h == 1) {
            p -= 1;
        } else if (h == 2) {
            p += 1;
        }
        if (mood.equals("friendly")) {
            p -= 1;
        }
        return Math.max(1, Math.min(p, 64));
    }

    private static String moodOf(ServerPlayer player, ShadyVillager shady) {
        return VillagerMemory.get(shady).moodToward(player, player.level().getGameTime());
    }

    private static void sendOpen(ServerPlayer player, ShadyVillager shady, String line) {
        String mood = moodOf(player, shady);
        List<ShadyOpenPayload.Entry> entries = new ArrayList<>();
        List<Offer> offers = shady.offers();
        for (int i = 0; i < offers.size(); i++) {
            Deal d = offers.get(i).deal;
            int price = priceOf(shady, i, mood);
            int haggle = shady.haggle[i] != 0 ? 1 : price <= 1 ? 2 : 0;
            entries.add(new ShadyOpenPayload.Entry(preview(d), new ItemStack(item(d.priceId), price),
                    shady.stock[i], haggle));
        }
        ServerPlayNetworking.send(player, new ShadyOpenPayload(shady.getId(), shady.shadiness, shady.dealerType(), line, entries));
    }

    private static String pitchOf(Deal d, String player) {
        return d.pitches.isEmpty() ? "..." : d.pitches.get(RAND.nextInt(d.pitches.size())).replace("{player}", player);
    }

    /** Right-click: he reacts to you, then shows his wares (unless he's not in the mood). */
    public static InteractionResult interact(ServerPlayer player, ShadyVillager shady) {
        VillagerMemory memory = VillagerMemory.get(shady);
        long now = player.level().getGameTime();
        String name = player.getName().getString();
        String mood = memory.moodToward(player, now);
        if (mood.equals("annoyed") || mood.equals("furious")) {
            if (now - memory.lastRefusal >= 40L) {
                memory.lastRefusal = now;
                VillagerChat.shadySay(shady, ShadyDialogue.pick("refuse", shady.typeName(), name));
            }
            return InteractionResult.SUCCESS;
        }
        List<Offer> offers = shady.offers();
        if (offers.isEmpty()) {
            // shady_deals.txt didn't load: nothing to sell, so don't open an empty screen
            VillagerChat.shadySay(shady, ShadyDialogue.pick("soldout", shady.typeName(), name));
            return InteractionResult.SUCCESS;
        }
        int feature = 0;
        for (int i = 0; i < offers.size(); i++) {
            if (shady.stock[i] > 0 && offers.get(i).deal.tier >= offers.get(feature).deal.tier) {
                feature = i;
            }
        }
        String pitch = pitchOf(offers.get(feature).deal, name);
        VillagerChat.shadySay(shady, ShadyDialogue.pick("open", shady.typeName(), name));
        VillagerChat.shadySay(shady, pitch);
        sendOpen(player, shady, pitch);
        return InteractionResult.SUCCESS;
    }

    /** Buy, haggle or ask about one of his offers. */
    public static void act(ServerPlayer player, ShadyVillager shady, int index, int kind) {
        if (!shady.isAlive() || player.distanceToSqr(shady) > 100.0D) {
            return;
        }
        List<Offer> offers = shady.offers();
        if (index < 0 || index >= offers.size()) {
            return;
        }
        Offer offer = offers.get(index);
        String name = player.getName().getString();
        String mood = moodOf(player, shady);
        if (mood.equals("annoyed") || mood.equals("furious")) {
            return;
        }
        String line;
        if (kind == ShadyActPayload.ASK) {
            line = pitchOf(offer.deal, name);
        } else if (shady.stock[index] <= 0) {
            line = ShadyDialogue.pick("soldout", shady.typeName(), name);
        } else if (kind == ShadyActPayload.HAGGLE) {
            line = haggle(shady, index, mood, name);
        } else {
            line = buy(player, shady, index, mood, name);
        }
        VillagerChat.shadySay(shady, line);
        sendOpen(player, shady, line);
    }

    private static String haggle(ShadyVillager shady, int index, String mood, String name) {
        if (shady.haggle[index] != 0) {
            return ShadyDialogue.pick("haggle_done", shady.typeName(), name);
        }
        if (priceOf(shady, index, mood) <= 1) {
            return ShadyDialogue.pick("haggle_floor", shady.typeName(), name);
        }
        // Twitchy dealers cave quickly (they want to be gone); showmen love an audience and hold out.
        double chance = 0.45D + (mood.equals("friendly") ? 0.15D : 0.0D) + (shady.shadiness <= 2 ? 0.05D : 0.0D)
                + (shady.dealerType() == 1 ? 0.10D : shady.dealerType() == 2 ? -0.10D : 0.0D);
        double roll = RAND.nextDouble();
        if (roll < chance) {
            shady.haggle[index] = 1;
            return ShadyDialogue.pick("haggle_win", shady.typeName(), name);
        }
        if (roll < chance + 0.40D) {
            shady.haggle[index] = 2;
            return ShadyDialogue.pick("haggle_lose", shady.typeName(), name);
        }
        shady.haggle[index] = 3;
        shady.stock[index] = 0;
        return ShadyDialogue.pick("haggle_pulled", shady.typeName(), name);
    }

    private static String buy(ServerPlayer player, ShadyVillager shady, int index, String mood, String name) {
        Deal d = shady.offers().get(index).deal;
        Item pay = item(d.priceId);
        int price = priceOf(shady, index, mood);
        int have = player.getInventory().clearOrCountMatchingItems(s -> s.is(pay), 0,
                player.inventoryMenu.getCraftSlots());
        if (have < price) {
            return ShadyDialogue.pick("broke", shady.typeName(), name);
        }
        player.getInventory().clearOrCountMatchingItems(s -> s.is(pay), price, player.inventoryMenu.getCraftSlots());
        player.containerMenu.broadcastChanges();
        ItemStack goods = build(player, d);
        CustomData.update(DataComponents.CUSTOM_DATA, goods, t -> t.putString(TAG_DEAL, d.key));
        if (!player.getInventory().add(goods)) {
            player.drop(goods, false);
        }
        shady.stock[index]--;
        player.sendSystemMessage(Component.literal("You bought ").append(goods.getHoverName())
                .append(goods.getCount() > 1 ? " x" + goods.getCount() : "").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        if (!d.solds.isEmpty() && RAND.nextInt(10) < 7) {
            return d.solds.get(RAND.nextInt(d.solds.size())).replace("{player}", name);
        }
        return ShadyDialogue.pick("sold", shady.typeName(), name);
    }
}
