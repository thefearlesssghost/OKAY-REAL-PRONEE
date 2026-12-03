package com.pronemod;

import com.pronemod.dialogue.DialogueLine;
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
import net.minecraft.world.phys.Vec3;

/**
 * Conversations you overhear. Walk past a few villagers standing together and now and then they're in the middle
 * of something: one starts a thread (the crops, the golem, that odd trader... or you, if they know you or you're
 * hard to miss), another answers, maybe a third chips in, and someone wraps it up. It's said among themselves,
 * so nobody turns to you; it shows as quiet subtitles for anyone within earshot.
 *
 * Kept light: checked every half second, one player at a time, with a cooldown per player and per group, and
 * likelier when you're walking past than standing about.
 */
public final class Overheard {
    private static final Random RAND = new Random();
    private static final double NOTICE = 10.0D;
    private static final Map<UUID, Long> playerNext = new HashMap<>();
    private static final Map<UUID, Long> groupNext = new HashMap<>();
    private static final Map<UUID, Vec3> lastPos = new HashMap<>();

    private Overheard() {
    }

    public static void tick(MinecraftServer server) {
        ProneConfig cfg = ProneConfig.get();
        if (!cfg.overheard || !cfg.groups || server.getTickCount() % cfg.every(10) != 3) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) {
                continue;
            }
            long now = level.getGameTime();
            List<List<Villager>> groups = null;
            for (ServerPlayer player : level.players()) {
                Vec3 pos = player.position();
                Vec3 last = lastPos.put(player.getUUID(), pos);
                if (player.isSpectator() || playerNext.getOrDefault(player.getUUID(), 0L) > now
                        || VillagerChat.busyWith(player)) {
                    continue;
                }
                boolean passing = last != null && last.distanceToSqr(pos) > 0.5D * 0.5D;
                if (RAND.nextDouble() >= (passing ? 0.22D : 0.07D)) {
                    continue;
                }
                if (groups == null) {
                    groups = VillagerGroups.groupsNow();
                }
                List<Villager> best = null;
                double bestD = NOTICE * NOTICE;
                for (List<Villager> g : groups) {
                    Villager first = g.get(0);
                    if (first.level() != level || groupNext.getOrDefault(GroupRule.lead(g).getUUID(), 0L) > now) {
                        continue;
                    }
                    boolean busy = false;
                    for (Villager m : g) {
                        busy |= VillagerChat.talkingTo(m) || VillagerGroups.isHanging(m) || m.isBaby();
                    }
                    double d = first.distanceToSqr(player);
                    if (!busy && d < bestD) {
                        bestD = d;
                        best = g;
                    }
                }
                if (best != null && converse(level, best, player)) {
                    playerNext.put(player.getUUID(), now + 500L + RAND.nextInt(400));
                }
            }
            if (lastPos.size() > 100) {
                lastPos.clear();
            }
            if (groupNext.size() > 200) {
                groupNext.values().removeIf(at -> at < now);
            }
        }
    }

    /** A hangout's members chatting (anyone near may overhear). */
    static void converse(ServerLevel level, List<Villager> members, boolean unused) {
        ServerPlayer near = null;
        if (!members.isEmpty()) {
            near = level.getNearestPlayer(members.get(0), 14.0D) instanceof ServerPlayer sp ? sp : null;
        }
        if (near == null) {
            return;
        }
        if (members.size() > 1 && RAND.nextInt(100) < 40) {
            // plain loitering talk: a remark and an answer, no thread
            List<Villager> order = new ArrayList<>(members);
            java.util.Collections.shuffle(order, RAND);
            if (VillagerChat.murmur(order.get(0), null, "hangout", Map.of(), 4) != null) {
                groupNext.put(GroupRule.lead(members).getUUID(), level.getGameTime() + 1400L + RAND.nextInt(800));
                VillagerChat.murmur(order.get(1), null, "hangout_reply", Map.of(), 20);
                return;
            }
        }
        converse(level, members, near);
    }

    /**
     * One overheard exchange in this group: an opener (which starts a thread), an answer, maybe a second answer,
     * maybe a closing remark. The lines queue up one after another, never over each other. Sometimes the thread
     * is about the player walking by. Returns whether anything was said.
     */
    static boolean converse(ServerLevel level, List<Villager> members, ServerPlayer passer) {
        if (members.size() < 2) {
            return false;
        }
        List<Villager> order = new ArrayList<>(members);
        java.util.Collections.shuffle(order, RAND);
        Villager a = order.get(0);
        Villager b = order.get(1);
        Villager c = order.size() > 2 ? order.get(2) : a;
        long nowTick = level.getGameTime();
        // two wits together trade quips
        List<Villager> wits = VillagerGroups.wits(order);
        if (wits.size() >= 2 && RAND.nextInt(100) < 45 && duet(level, members, wits.get(0), wits.get(1))) {
            return true;
        }
        // or a neighbour repeats something a wit said lately
        if (VillagerChat.gossipJoke(a, b, nowTick)) {
            groupNext.put(GroupRule.lead(members).getUUID(), nowTick + 1400L + RAND.nextInt(800));
            return true;
        }
        ServerPlayer about = passer != null && !passer.isSpectator() && passer.distanceToSqr(a) < 14.0D * 14.0D
                && RAND.nextInt(100) < 35 ? passer : null;
        DialogueLine opener = null;
        if (about != null) {
            opener = VillagerChat.murmur(a, about, "overheard_you", Map.of(), 4);
        }
        if (opener == null) {
            about = null;
            opener = VillagerChat.murmur(a, null, "overheard", Map.of(), 4);
        }
        if (opener == null || opener.sets.get("thread") == null) {
            return opener != null;
        }
        groupNext.put(GroupRule.lead(members).getUUID(), level.getGameTime() + 1400L + RAND.nextInt(800));
        Map<String, String> thread = Map.of("thread", opener.sets.get("thread"));
        DialogueLine first = VillagerChat.murmur(b, about, "overheard_reply", thread, 20);
        if (first == null) {
            return true;
        }
        if (RAND.nextInt(100) < 55) {
            // the third speaker won't just repeat the second
            VillagerMemory.get(c).remember(first.id);
            VillagerChat.murmur(c, about, "overheard_reply", thread, 20);
        }
        if (RAND.nextInt(100) < 50) {
            VillagerChat.murmur(RAND.nextBoolean() ? a : b, about, "overheard_end", thread, 20);
        }
        // a wit who hasn't said anything adds a deadpan aside
        if (!wits.isEmpty() && RAND.nextInt(100) < 22) {
            VillagerChat.murmur(wits.get(RAND.nextInt(wits.size())), about, "aside", Map.of(), 40);
        }
        return true;
    }

    /** Two wits: a quip, a comeback, and sometimes the last word. */
    private static boolean duet(ServerLevel level, List<Villager> members, Villager a, Villager b) {
        DialogueLine opener = VillagerChat.murmur(a, null, "duet", Map.of(), 4);
        if (opener == null || opener.sets.get("thread") == null) {
            return opener != null;
        }
        groupNext.put(GroupRule.lead(members).getUUID(), level.getGameTime() + 1400L + RAND.nextInt(800));
        Map<String, String> thread = Map.of("thread", opener.sets.get("thread"));
        if (VillagerChat.murmur(b, null, "duet_reply", thread, 20) != null && RAND.nextInt(100) < 70) {
            VillagerChat.murmur(a, null, "duet_end", thread, 20);
        }
        return true;
    }
}
