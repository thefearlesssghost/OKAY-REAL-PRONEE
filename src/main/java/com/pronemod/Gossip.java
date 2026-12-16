package com.pronemod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.npc.Villager;

/**
 * Word gets around. When you threaten, hit or keep insulting a villager (or apologise, or are kind to one who likes
 * you), that villager has news about you. Every so often a villager with fresh news passes it to a neighbour standing
 * nearby, who may pass it on again (two hands at most, within a day of it happening). Each villager who hears it
 * thinks a little worse (or better) of you, greets you knowing it ("Heard you scared our librarian"), and if you're
 * close enough you may overhear them telling each other.
 *
 * News is "kind:victim:hops:name" on the hearer's opinion of you; only the latest news about you is kept, so an
 * apology after a threat travels behind it and catches up.
 */
public final class Gossip {
    /** News older than this (a Minecraft day) is no longer worth telling. */
    public static final long FRESH = 24000L;
    private static final int MAX_HOPS = 2;
    private static final int EVERY = 200;
    private static final double HEAR = 16.0D;
    private static final Random RAND = new Random();

    private Gossip() {
    }

    /** Parsed news. */
    public record News(String kind, String victim, int hops, String name, long at) {
        public boolean bad() {
            return kind.equals("threat") || kind.equals("hit") || kind.equals("rude");
        }

        public int delta() {
            switch (kind) {
                case "threat":
                case "hit":
                    return -2;
                case "rude":
                    return -1;
                default:
                    return 1;
            }
        }

        String encode() {
            return kind + ":" + victim + ":" + hops + ":" + name;
        }
    }

    public static News news(VillagerMemory.Opinion o, long now) {
        if (o == null || o.news == null || now - o.newsAt > FRESH) {
            return null;
        }
        String[] p = o.news.split(":", 4);
        if (p.length < 4) {
            return null;
        }
        try {
            return new News(p[0], p[1], Integer.parseInt(p[2]), p[3], o.newsAt);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Second-hand news this villager has about the player, or null. (First-hand news is just their own memory.) */
    public static News heard(VillagerMemory.Opinion o, long now) {
        News n = news(o, now);
        return n != null && n.hops > 0 ? n : null;
    }

    /** The same kind of news isn't news again this soon (so complimenting someone ten times doesn't win the village). */
    private static final long REPEAT = 6000L;

    /**
     * Something happened between the player and this villager that's worth telling. Returns the news, or null if
     * it isn't new (the same thing happened lately) or the villager isn't part of the village.
     */
    public static News record(Villager victim, Player player, String kind, long now) {
        if (victim instanceof ShadyVillager) {
            return null; // the dealer keeps to himself
        }
        VillagerMemory.Opinion o = VillagerMemory.get(victim).opinion(player, now);
        News old = news(o, now);
        if (old != null && old.hops == 0 && old.kind.equals(kind) && now - old.at < REPEAT) {
            return null;
        }
        String job = com.pronemod.dialogue.Slots.job(jobFacts(victim));
        News n = new News(kind, job, 0, player.getGameProfile().getName(), now);
        o.news = n.encode();
        o.newsAt = now;
        return n;
    }

    /**
     * Villagers who saw it happen (or were standing right there) already know: they're marked as having heard, so
     * nobody tells them later and counts it against you twice.
     */
    public static void alreadyKnow(News n, Player player, Iterable<Villager> who, long now) {
        if (n == null) {
            return;
        }
        String hearer = n.kind + ":" + n.victim + ":1:" + n.name;
        for (Villager v : who) {
            VillagerMemory.Opinion o = VillagerMemory.get(v).opinion(player, now);
            if (o.newsAt < n.at) {
                o.news = hearer;
                o.newsAt = n.at;
            }
        }
    }

    private static com.pronemod.dialogue.Facts jobFacts(Villager v) {
        return new com.pronemod.dialogue.Facts().add("job", VillagerChat.job(v));
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % EVERY != 7) {
            return;
        }
        ServerLevel level = server.overworld();
        long now = level.getGameTime();
        Set<Villager> seen = new HashSet<>();
        for (ServerPlayer p : level.players()) {
            for (Villager v : level.getEntitiesOfClass(Villager.class, p.getBoundingBox().inflate(64.0D, 32.0D, 64.0D),
                    Villager::isAlive)) {
                if (seen.add(v) && !(v instanceof ShadyVillager)) {
                    spread(level, v, now);
                }
            }
        }
    }

    /** One round of telling among the villagers around a spot (the self-test uses it; no player needs to be there). */
    public static void spreadNear(ServerLevel level, net.minecraft.core.BlockPos at, long now) {
        for (Villager v : level.getEntitiesOfClass(Villager.class, new net.minecraft.world.phys.AABB(at).inflate(48.0D, 24.0D, 48.0D),
                x -> x.isAlive() && !(x instanceof ShadyVillager))) {
            spread(level, v, now);
        }
    }

    private static void spread(ServerLevel level, Villager teller, long now) {
        VillagerMemory memory = VillagerMemory.get(teller);
        for (Map.Entry<String, VillagerMemory.Opinion> e : new ArrayList<>(memory.opinions().entrySet())) {
            News n = news(e.getValue(), now);
            if (n == null || n.hops >= MAX_HOPS || RAND.nextInt(100) >= 30) {
                continue;
            }
            List<Villager> near = level.getEntitiesOfClass(Villager.class,
                    teller.getBoundingBox().inflate(HEAR, 4.0D, HEAR),
                    v -> v != teller && v.isAlive() && !(v instanceof ShadyVillager));
            if (near.isEmpty()) {
                continue;
            }
            Villager listener = near.get(RAND.nextInt(near.size()));
            VillagerMemory.Opinion heard = VillagerMemory.get(listener).opinionOf(e.getKey(), now);
            if (heard.newsAt >= n.at) {
                continue; // already heard this (or something newer)
            }
            News passed = new News(n.kind, n.victim, n.hops + 1, n.name, n.at);
            heard.news = passed.encode();
            heard.newsAt = n.at;
            VillagerMemory.change(heard, passed.delta());
            VillagerMemory.gossip(heard, now, passed.bad());
            // anyone close enough overhears it
            if (level.getNearestPlayer(teller, 16.0D) != null) {
                Map<String, String> facts = Map.of("gossip", n.kind, "victim", n.victim);
                Map<String, String> subs = Map.of("name", n.name);
                if (VillagerChat.speakWith(teller, null, "gossip_tell", facts, 4, true, subs) != null) {
                    VillagerChat.speakWith(listener, null, "gossip_reply", facts, 30, true, subs);
                }
            }
            return; // one piece of news per villager per round
        }
    }
}
