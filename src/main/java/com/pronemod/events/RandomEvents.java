package com.pronemod.events;

import com.pronemod.ProneConfig;
import com.pronemod.ShadyVillager;
import com.pronemod.VillagerChat;
import com.pronemod.VillagerGroups;
import com.pronemod.VillagerMemory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;

/**
 * Random events: now and then something happens to a villager near a player (a beggar, a lost keepsake, someone
 * in a mood). The villager gets a temporary Event tag for as long as it lasts (it shows on the talk popup,
 * and routes, groups and chatter leave that villager alone). Events start rarely, never stack up near one
 * player, and always end on their own.
 */
public final class RandomEvents {
    private static final Random RAND = new Random();
    private static final Map<UUID, RandomEvent> active = new HashMap<>();
    /** The second villager of an event (the one a parcel goes to), by UUID. */
    private static final Map<UUID, RandomEvent> partners = new HashMap<>();
    /** The scenarios used lately, so the same one doesn't come round again soon. */
    private static final java.util.ArrayDeque<String> recentScenarios = new java.util.ArrayDeque<>();
    private static long nextAt;

    private RandomEvents() {
    }

    /** Whether this villager is in the middle of an event (it carries the Event tag). */
    public static boolean tagged(Villager v) {
        return (!active.isEmpty() && active.containsKey(v.getUUID()))
                || (!partners.isEmpty() && partners.containsKey(v.getUUID()));
    }

    // ---- event items: a parcel or a lost thing only means anything while its event is running ----

    /** Ids of the items running events have handed out or hidden. */
    private static final java.util.Set<String> liveItems = new java.util.HashSet<>();
    /** Leftover event items found loading in (a chunk saved mid-event, a restart): removed next tick. */
    private static final List<net.minecraft.world.entity.Entity> stale = new ArrayList<>();

    static void itemIssued(String id) {
        liveItems.add(id);
    }

    static void itemRetired(String id) {
        liveItems.remove(id);
    }

    /** The event id on an item stack, or null if it isn't an event item. */
    static String itemId(net.minecraft.world.item.ItemStack stack) {
        net.minecraft.world.item.component.CustomData data = stack.get(
                net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        net.minecraft.nbt.CompoundTag tag = data.copyTag();
        return tag.contains(ScenarioEvent.KEY) ? tag.getString(ScenarioEvent.KEY) : null;
    }

    /** Called for every entity loading in: an event item whose event is over is swept away. */
    public static void onEntityLoad(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof net.minecraft.world.entity.item.ItemEntity ie) {
            String id = itemId(ie.getItem());
            if (id != null && !liveItems.contains(id)) {
                stale.add(ie);
            }
        }
    }

    /** The server is stopping: end every event now, so nothing it placed in the world gets saved. */
    public static void stop() {
        endAll();
        clear();
    }

    public static void clear() {
        liveItems.clear();
        stale.clear();
        active.clear();
        partners.clear();
        recentScenarios.clear();
        nextAt = 0L;
    }

    /** The player talked to a villager: an event gets first say. Returns true if it took the talk. */
    public static boolean onTalk(ServerPlayer player, Villager v, int action) {
        long now = v.level().getGameTime();
        RandomEvent e = active.get(v.getUUID());
        if (e != null) {
            return e.onTalk(player, action, now);
        }
        RandomEvent p = partners.get(v.getUUID());
        return p != null && p.onPartnerTalk(player, action, now);
    }

    public static void tick(MinecraftServer server) {
        if (!stale.isEmpty()) {
            for (net.minecraft.world.entity.Entity e : stale) {
                e.discard();
            }
            stale.clear();
        }
        ProneConfig cfg = ProneConfig.get();
        if (!cfg.events) {
            endAll();
            return;
        }
        long t = server.getTickCount();
        if (t % 10 == 0 && !active.isEmpty()) {
            update();
        }
        if (t % cfg.every(100) == 37) {
            maybeStart(server, cfg);
        }
    }

    private static void endAll() {
        for (RandomEvent e : new ArrayList<>(active.values())) {
            if (e.villager.level() instanceof ServerLevel level) {
                e.cleanup(level);
            }
        }
        active.clear();
        partners.clear();
    }

    private static void update() {
        for (RandomEvent e : new ArrayList<>(active.values())) {
            Villager v = e.villager;
            if (!(v.level() instanceof ServerLevel level)) {
                active.remove(v.getUUID());
                if (e.partner() != null) {
                    partners.remove(e.partner().getUUID());
                }
                continue;
            }
            long now = level.getGameTime();
            if (!v.isAlive() || v.isRemoved()) {
                e.finish();
            } else {
                e.tick(level, now);
                if (!e.done() && now >= e.endsAt) {
                    e.timeUp(level, now);
                    e.finish();
                }
            }
            if (e.done()) {
                e.cleanup(level);
                active.remove(v.getUUID());
                if (e.partner() != null) {
                    partners.remove(e.partner().getUUID());
                }
            }
        }
    }

    private static void maybeStart(MinecraftServer server, ProneConfig cfg) {
        if (active.size() >= cfg.maxEvents) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) {
                continue;
            }
            long now = level.getGameTime();
            if (now < nextAt || RAND.nextInt(100) >= 40) {
                return;
            }
            List<ServerPlayer> players = new ArrayList<>();
            for (ServerPlayer p : level.players()) {
                if (!p.isSpectator() && p.isAlive()) {
                    players.add(p);
                }
            }
            if (players.isEmpty()) {
                continue;
            }
            ServerPlayer player = players.get(RAND.nextInt(players.size()));
            if (eventNear(player)) {
                return;
            }
            List<Villager> pool = level.getEntitiesOfClass(Villager.class,
                    player.getBoundingBox().inflate(26.0D, 8.0D, 26.0D),
                    v -> free(v) && v.distanceToSqr(player) > 64.0D);
            RandomEvent ev = make(level, pool, now);
            if (ev != null) {
                active.put(ev.villager.getUUID(), ev);
                if (ev.partner() != null) {
                    partners.put(ev.partner().getUUID(), ev);
                }
                nextAt = now + (long) (cfg.eventGap * 1200L * (0.5D + RAND.nextDouble()));
            }
            return;
        }
    }

    private static boolean eventNear(ServerPlayer player) {
        for (RandomEvent e : active.values()) {
            if (e.villager.level() == player.level() && e.villager.distanceToSqr(player) < 48.0D * 48.0D) {
                return true;
            }
        }
        return false;
    }

    /** A villager nothing else is happening to. */
    private static boolean free(Villager v) {
        return v.isAlive() && !v.isRemoved() && !v.isBaby() && !v.isSleeping() && !(v instanceof ShadyVillager)
                && v.getTradingPlayer() == null && !VillagerChat.talkingTo(v) && !tagged(v)
                && VillagerGroups.party(v).size() <= 1 && !VillagerGroups.isHanging(v)
                && !v.getBrain().isActive(Activity.PANIC);
    }

    private static RandomEvent make(ServerLevel level, List<Villager> pool, long now) {
        if (pool.isEmpty()) {
            return null;
        }
        if (VillagerChat.scenarios() != null && RAND.nextInt(100) < 75) {
            RandomEvent sc = ScenarioEvent.create(level, pool, now, RAND, recentScenarios);
            if (sc != null) {
                return sc;
            }
        }
        boolean beggarFirst = RAND.nextBoolean();
        RandomEvent e = beggarFirst ? beggar(level, pool, now) : rude(level, pool, now);
        return e != null ? e : beggarFirst ? rude(level, pool, now) : beggar(level, pool, now);
    }

    private static RandomEvent beggar(ServerLevel level, List<Villager> pool, long now) {
        if (!level.isDay()) {
            return null;
        }
        List<Villager> outside = new ArrayList<>();
        List<Villager> idle = new ArrayList<>();
        for (Villager v : pool) {
            if (level.canSeeSky(v.blockPosition())) {
                outside.add(v);
                String job = VillagerChat.job(v);
                if (job.equals("none") || job.equals("nitwit")) {
                    idle.add(v);
                }
            }
        }
        List<Villager> from = !idle.isEmpty() ? idle : outside;
        return from.isEmpty() ? null : new BeggarEvent(from.get(RAND.nextInt(from.size())), now);
    }

    private static RandomEvent rude(ServerLevel level, List<Villager> pool, long now) {
        List<Villager> moody = new ArrayList<>();
        for (Villager v : pool) {
            String p = VillagerMemory.personality(v);
            boolean fits = VillagerMemory.humorous(v) || p.equals("grumpy") || p.equals("proud");
            if (fits && !level.getEntitiesOfClass(Villager.class, v.getBoundingBox().inflate(12.0D, 4.0D, 12.0D),
                    o -> o != v && o.isAlive() && !o.isBaby()).isEmpty()) {
                moody.add(v);
            }
        }
        return moody.isEmpty() ? null : new RudeEvent(moody.get(RAND.nextInt(moody.size())), now);
    }
}
