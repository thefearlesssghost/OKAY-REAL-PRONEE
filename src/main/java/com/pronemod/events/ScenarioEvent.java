package com.pronemod.events;

import com.pronemod.TalkPayload;
import com.pronemod.VillagerChat;
import com.pronemod.VillagerMemory;
import com.pronemod.dialogue.Facts;
import com.pronemod.dialogue.Scenario;
import com.pronemod.dialogue.ScenarioBank;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * One scenario from scenarios.txt, played out. The scenario says what happens (its mechanic: carry a parcel,
 * find a lost thing, bring something they need, walk them home, or a choice you answer by greeting or
 * antagonizing) and when it fits (weather, biome, time, how the villager feels about you, their job). Every line
 * it says is picked with the scenario's own tags (scenario=, event=, biome=, choice=...), so the dialogue
 * written for one scenario can only ever come out of that scenario.
 *
 * Greeting is yes (or "hello, I have it"), antagonizing is no, goodbye is "not now". How it went (helped,
 * refused, failed) is remembered by the villager and brought up on a later visit.
 */
public final class ScenarioEvent extends RandomEvent {
    static final String KEY = "prone_event";
    private static final String[] COMPASS = {"east", "southeast", "south", "southwest", "west", "northwest", "north",
            "northeast"};

    private final Scenario sc;
    private final String biome;
    private final String itemId = UUID.randomUUID().toString();
    private final Villager partner;
    private final BlockPos spot;
    private final Map<String, String> subs = new HashMap<>();
    private final int payAmount;

    private UUID itemEntity;
    private UUID owner;
    private boolean asked;
    private boolean accepted;
    private boolean following;
    private String choice;
    private long nextAsk;
    private long nextNudge;

    private ScenarioEvent(Scenario sc, Villager v, long now, String biome, Villager partner, BlockPos spot) {
        super(v, now, lasts(sc));
        RandomEvents.itemIssued(itemId);
        this.sc = sc;
        this.biome = biome;
        this.partner = partner;
        this.spot = spot;
        this.nextAsk = now + 40L;
        int[] pay = sc.range(sc.mechanic.equals("choice") ? "pa" : "pay", 1, 3);
        this.payAmount = pay[0] + RAND.nextInt(pay[1] - pay[0] + 1);
        subs.put("item", sc.say());
        subs.put("pay", payAmount + (payAmount == 1 ? " emerald" : " emeralds"));
        if (partner != null) {
            subs.put("target", phrase(VillagerChat.job(partner)));
            subs.put("where", hint(v, partner.getX(), partner.getZ()));
        } else if (spot != null) {
            subs.put("where", hint(v, spot.getX() + 0.5D, spot.getZ() + 0.5D));
        }
    }

    private static long lasts(Scenario sc) {
        return switch (sc.mechanic) {
            case "carry" -> 12000L;
            case "find" -> 18000L;
            case "choice" -> 4800L;
            default -> 9000L;
        };
    }

    @Override
    public String id() {
        return sc.id;
    }

    @Override
    protected Map<String, String> extra() {
        Map<String, String> m = new HashMap<>();
        m.put("scenario", sc.id);
        m.put("event", sc.category);
        m.put("mechanic", sc.mechanic);
        m.put("biome", biome);
        if (choice != null) {
            m.put("choice", choice);
        }
        return m;
    }

    @Override
    protected Villager partner() {
        return partner;
    }

    // ---- choosing a scenario -------------------------------------------------------------------------

    /**
     * Picks a scenario that fits right now (this weather, this country, this time of day, how the villager feels
     * about the player nearby, their job) and sets it up. Null if nothing fits or can be set up.
     */
    public static RandomEvent create(ServerLevel level, List<Villager> pool, long now, Random rand,
                                     Deque<String> recent) {
        ScenarioBank bank = VillagerChat.scenarios();
        if (bank == null || pool.isEmpty()) {
            return null;
        }
        List<String> categories = new ArrayList<>(Scenario.CATEGORIES);
        Collections.shuffle(categories, rand);
        for (int attempt = 0; attempt < 5; attempt++) {
            Villager v = pool.get(rand.nextInt(pool.size()));
            ServerPlayer player = level.getNearestPlayer(v, 48.0D) instanceof ServerPlayer sp ? sp : null;
            if (player == null) {
                continue;
            }
            Facts ctx = context(level, v, player, now);
            if (ctx == null) {
                continue;
            }
            List<Scenario> fit = new ArrayList<>();
            for (Scenario s : bank.inCategory(categories.get(attempt % categories.size()))) {
                if (s.fits(ctx) && !recent.contains(s.id)) {
                    fit.add(s);
                }
            }
            while (!fit.isEmpty()) {
                double total = 0.0D;
                for (Scenario s : fit) {
                    total += s.weight();
                }
                double r = rand.nextDouble() * total;
                Scenario pick = fit.get(fit.size() - 1);
                for (Scenario s : fit) {
                    r -= s.weight();
                    if (r < 0.0D) {
                        pick = s;
                        break;
                    }
                }
                fit.remove(pick);
                ScenarioEvent ev = build(level, pool, v, pick, ctx, now);
                if (ev != null) {
                    recent.addLast(pick.id);
                    while (recent.size() > 18) {
                        recent.removeFirst();
                    }
                    return ev;
                }
            }
        }
        return null;
    }

    /** The facts a scenario's "when" is checked against. Null for a villager who isn't speaking to you. */
    private static Facts context(ServerLevel level, Villager v, ServerPlayer player, long now) {
        String mood = VillagerMemory.mood(VillagerMemory.get(v).opinion(player, now).score);
        if (mood.equals("furious")) {
            return null;
        }
        Facts f = new Facts();
        f.add("mood", mood);
        f.add("time", level.isDay() ? "day" : "night");
        if (level.isThundering()) {
            f.add("weather", "rain").add("weather", "thunder");
        } else {
            f.add("weather", level.isRaining() ? "rain" : "clear");
        }
        f.add("biome", BiomeKind.of(level, v.blockPosition()));
        f.add("job", VillagerChat.job(v));
        f.add("personality", VillagerMemory.personality(v));
        f.add("humor", VillagerMemory.humorous(v) ? "dry" : "sincere");
        return f;
    }

    private static ScenarioEvent build(ServerLevel level, List<Villager> pool, Villager v, Scenario s, Facts ctx,
                                       long now) {
        String biome = ctx.one("biome");
        switch (s.mechanic) {
            case "carry": {
                Villager target = target(pool, v, s.list("target"));
                return target == null ? null : new ScenarioEvent(s, v, now, biome, target, null);
            }
            case "find": {
                BlockPos at = findSpot(level, v, s.param("terrain", "flat"));
                if (at == null) {
                    return null;
                }
                ScenarioEvent ev = new ScenarioEvent(s, v, now, biome, null, at);
                ev.hide(level, at);
                return ev;
            }
            case "escort": {
                BlockPos home = home(level, v);
                return home == null ? null : new ScenarioEvent(s, v, now, biome, null, home);
            }
            default:
                return new ScenarioEvent(s, v, now, biome, null, null);
        }
    }

    private static Villager target(List<Villager> pool, Villager giver, List<String> jobs) {
        List<Villager> match = new ArrayList<>();
        List<Villager> any = new ArrayList<>();
        for (Villager p : pool) {
            double d2 = giver.distanceToSqr(p);
            if (p == giver || d2 < 36.0D || d2 > 42.0D * 42.0D) {
                continue;
            }
            any.add(p);
            if (jobs.contains(VillagerChat.job(p))) {
                match.add(p);
            }
        }
        List<Villager> from = !match.isEmpty() ? match : jobs.contains("any") ? any : List.of();
        return from.isEmpty() ? null : from.get(RAND.nextInt(from.size()));
    }

    private static BlockPos home(ServerLevel level, Villager v) {
        GlobalPos gp = v.getBrain().getMemory(MemoryModuleType.HOME).orElse(null);
        if (gp == null || gp.dimension() != level.dimension()) {
            return null;
        }
        double d2 = v.distanceToSqr(gp.pos().getX() + 0.5D, v.getY(), gp.pos().getZ() + 0.5D);
        return d2 >= 28.0D * 28.0D && d2 <= 90.0D * 90.0D ? gp.pos() : null;
    }

    // ---- hiding something ----------------------------------------------------------------------------

    /** Somewhere nearby for a lost thing: flat ground, the highest ground around (a ridge), or by the water. */
    private static BlockPos findSpot(ServerLevel level, Villager v, String terrain) {
        BlockPos best = null;
        int tries = terrain.equals("ridge") ? 40 : 24;
        for (int i = 0; i < tries; i++) {
            double angle = RAND.nextDouble() * Math.PI * 2.0D;
            double dist = 14.0D + RAND.nextDouble() * 26.0D;
            int x = (int) Math.floor(v.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(v.getZ() + Math.sin(angle) * dist);
            if (!level.hasChunkAt(new BlockPos(x, v.getBlockY(), z))) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos at = new BlockPos(x, y, z);
            if (!level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)
                    || !level.getFluidState(at).isEmpty() || !level.getBlockState(at).isAir()) {
                continue;
            }
            if (terrain.equals("shore") && !waterBeside(level, x, z)) {
                continue;
            }
            if (terrain.equals("ridge")) {
                if (best == null || y > best.getY()) {
                    best = at;
                }
                continue;
            }
            return at;
        }
        return best;
    }

    private static boolean waterBeside(ServerLevel level, int x, int z) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int nx = x + dx;
                int nz = z + dz;
                if (!level.hasChunkAt(new BlockPos(nx, 64, nz))) {
                    continue;
                }
                int ny = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz) - 1;
                if (level.getFluidState(new BlockPos(nx, ny, nz)).is(FluidTags.WATER)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void hide(ServerLevel level, BlockPos at) {
        ItemStack stack = named(item(sc.param("item", "stick")));
        ItemEntity drop = new ItemEntity(level, at.getX() + 0.5D, at.getY() + 0.2D, at.getZ() + 0.5D, stack);
        drop.setUnlimitedLifetime();
        drop.setGlowingTag(true);
        drop.setDeltaMovement(0.0D, 0.0D, 0.0D);
        level.addFreshEntity(drop);
        itemEntity = drop.getUUID();
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(path)).orElse(Items.STICK);
    }

    /** A copy of the scenario's item, named and marked so only this event's counts. */
    private ItemStack named(Item item) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(sc.label()));
        CompoundTag tag = new CompoundTag();
        tag.putString(KEY, itemId);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    private boolean isTheItem(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && itemId.equals(data.copyTag().getString(KEY));
    }

    /** Whether this is something the scenario asks you to bring ("bread", "*_wool"...). */
    private boolean wanted(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        for (String pattern : sc.list("want")) {
            boolean ok = pattern.startsWith("*") ? path.endsWith(pattern.substring(1))
                    : pattern.endsWith("*") ? path.startsWith(pattern.substring(0, pattern.length() - 1))
                    : path.equals(pattern);
            if (ok) {
                return true;
            }
        }
        return false;
    }

    private static String phrase(String job) {
        return switch (job) {
            case "none" -> "that neighbour";
            case "nitwit" -> "the nitwit";
            default -> "the " + job;
        };
    }

    private static String hint(Villager from, double tx, double tz) {
        double dx = tx - from.getX();
        double dz = tz - from.getZ();
        double deg = Math.toDegrees(Math.atan2(dz, dx));
        int idx = Math.floorMod(Math.round((float) (deg / 45.0D)), 8);
        long blocks = Math.round(Math.sqrt(dx * dx + dz * dz) / 5.0D) * 5L;
        return "somewhere " + COMPASS[idx] + " of here, about " + Math.max(10L, blocks) + " blocks off";
    }

    // ---- playing it ----------------------------------------------------------------------------------

    @Override
    protected void tick(ServerLevel level, long now) {
        ServerPlayer near = nearest(level, 18.0D);
        if (following) {
            follow(level, near, now);
            return;
        }
        if (near == null) {
            return;
        }
        stay();
        villager.getLookControl().setLookAt(near, 30.0F, 30.0F);
        if (!asked && now >= nextAsk && near.distanceToSqr(villager) < 12.0D * 12.0D) {
            asked = true;
            murmur(near, "ev_ask", subs);
        }
    }

    private void follow(ServerLevel level, ServerPlayer near, long now) {
        ServerPlayer owner = this.owner == null ? null : level.getPlayerByUUID(this.owner) instanceof ServerPlayer sp
                ? sp : null;
        ServerPlayer leader = owner != null ? owner : near;
        if (leader == null) {
            return;
        }
        double toLeader = villager.distanceToSqr(leader);
        double toHome = villager.distanceToSqr(spot.getX() + 0.5D, villager.getY(), spot.getZ() + 0.5D);
        if (toHome < 6.0D * 6.0D && toLeader < 14.0D * 14.0D) {
            say(leader, "ev_done", subs, 20);
            reward(leader, payAmount);
            favor(leader, 3);
            end(leader, "helped", now);
            return;
        }
        if (toLeader > 26.0D * 26.0D) {
            if (now >= nextNudge) {
                nextNudge = now + 400L;
                murmur(leader, "ev_nudge", subs);
            }
            stay();
            return;
        }
        if (toLeader > 4.0D * 4.0D) {
            villager.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                    new WalkTarget(new EntityTracker(leader, false), 0.62F, 3));
        } else {
            stay();
        }
    }

    @Override
    protected boolean onTalk(ServerPlayer player, int action, long now) {
        if (!asked) {
            asked = true; // they were about to ask: here it is
            say(player, "ev_ask", subs, 20);
            return true;
        }
        if (action == TalkPayload.GOODBYE) {
            say(player, "ev_wait", subs, 20);
            return true;
        }
        if (sc.mechanic.equals("choice")) {
            return talkChoice(player, action, now);
        }
        ItemStack held = player.getMainHandItem();
        if (action == TalkPayload.ANTAGONIZE) {
            say(player, "ev_no", subs, 20);
            favor(player, -1);
            end(player, accepted ? "failed" : "refused", now);
            return true;
        }
        switch (sc.mechanic) {
            case "carry":
                return talkCarry(player, now);
            case "find":
                return talkFind(player, held, now);
            case "supply":
                return talkSupply(player, held, now);
            default:
                return talkEscort(player, now);
        }
    }

    private boolean talkChoice(ServerPlayer player, int action, long now) {
        boolean a = action == TalkPayload.GREET;
        choice = a ? "a" : "b";
        int[] range = sc.range(a ? "pa" : "pb", 0, 0);
        int pay = range[0] + RAND.nextInt(range[1] - range[0] + 1);
        subs.put("pay", pay + (pay == 1 ? " emerald" : " emeralds"));
        say(player, "ev_done", subs, 25);
        say(player, "ev_after", subs, 130); // a last word, a few seconds on
        reward(player, pay);
        favor(player, sc.number(a ? "fa" : "fb", 0));
        end(player, a ? "helped" : "refused", now);
        return true;
    }

    private boolean talkCarry(ServerPlayer player, long now) {
        if (!accepted) {
            accepted = true;
            owner = player.getUUID();
            give(player, named(item(sc.param("item", "bread"))));
            say(player, "ev_yes", subs, 20);
            return true;
        }
        say(player, "ev_nudge", subs, 20);
        return true;
    }

    private boolean talkFind(ServerPlayer player, ItemStack held, long now) {
        if (isTheItem(held)) {
            held.shrink(1);
            say(player, "ev_done", subs, 20);
            reward(player, payAmount);
            favor(player, 4);
            end(player, "helped", now);
            return true;
        }
        if (!accepted) {
            accepted = true;
            owner = player.getUUID();
            say(player, "ev_yes", subs, 20);
            say(player, "ev_hint", subs, 95);
            return true;
        }
        say(player, "ev_nudge", subs, 20);
        return true;
    }

    private boolean talkSupply(ServerPlayer player, ItemStack held, long now) {
        int need = sc.number("count", 1);
        if (wanted(held) && held.getCount() >= need) {
            if (!player.getAbilities().instabuild) {
                held.shrink(need);
            }
            say(player, "ev_done", subs, 20);
            for (String give : sc.list("give")) {
                ItemStack stack = new ItemStack(item(give), Math.max(1, sc.number("givecount", 1)));
                give(player, stack);
            }
            reward(player, sc.has("pay") ? payAmount : 0);
            favor(player, 3);
            end(player, "helped", now);
            return true;
        }
        if (!accepted) {
            accepted = true;
            owner = player.getUUID();
            say(player, "ev_yes", subs, 20);
            return true;
        }
        say(player, "ev_nudge", subs, 20);
        return true;
    }

    private boolean talkEscort(ServerPlayer player, long now) {
        if (!accepted) {
            accepted = true;
            following = true;
            owner = player.getUUID();
            say(player, "ev_yes", subs, 20);
            return true;
        }
        say(player, "ev_nudge", subs, 20);
        return true;
    }

    @Override
    protected boolean onPartnerTalk(ServerPlayer player, int action, long now) {
        if (action != TalkPayload.GREET || !accepted || partner == null || !isTheItem(player.getMainHandItem())) {
            return false;
        }
        player.getMainHandItem().shrink(1);
        VillagerChat.lookAt(partner, player);
        VillagerChat.speakWith(partner, player, "ev_receive", extra(), 20, false, subs);
        reward(player, payAmount);
        favor(player, 3);
        end(player, "helped", now);
        return true;
    }

    @Override
    protected void timeUp(ServerLevel level, long now) {
        ServerPlayer near = nearest(level, 22.0D);
        if (near != null && asked) {
            murmur(near, "ev_late", subs);
        }
        if (accepted && owner != null && level.getPlayerByUUID(owner) instanceof ServerPlayer p) {
            end(p, "failed", now);
        }
    }

    @Override
    protected void cleanup(ServerLevel level) {
        RandomEvents.itemRetired(itemId);
        if (itemEntity != null && level.getEntity(itemEntity) instanceof ItemEntity ie) {
            ie.discard();
        }
        // a parcel never delivered, or a find picked up and never handed in, goes back with the event
        for (ServerPlayer p : level.players()) {
            net.minecraft.world.entity.player.Inventory inv = p.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                if (isTheItem(inv.getItem(i))) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
            }
        }
    }

    // ---- results -------------------------------------------------------------------------------------

    private void end(ServerPlayer player, String how, long now) {
        VillagerMemory.noteEvent(villager, player, now, sc.category, how);
        if (how.equals("helped")) {
            EventAdvancements.helped(player, sc.category, sc.mechanic);
        }
        following = false;
        finish();
    }

    private void reward(ServerPlayer player, int emeralds) {
        if (emeralds > 0) {
            give(player, new ItemStack(Items.EMERALD, emeralds));
        }
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (!player.addItem(stack) && !stack.isEmpty()) {
            player.drop(stack, false);
        }
    }
}
