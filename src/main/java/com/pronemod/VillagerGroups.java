package com.pronemod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Villagers in small groups. Two to four villagers close together count as a group (usually a pair; a quartet is
 * rare), and a group is something you talk to as a whole: the whole group faces you, shares one conversation (and
 * one opinion of you), and answers in turn, each in their own voice. When things get tense the group decides
 * together whether to stand firm, back down or run. Neighbours also gossip about how you treated one of them.
 *
 * Groups form on their own and through "hangouts": now and then a few idle villagers wander out to the side of
 * a street and relax there together for a minute or two. Idle villagers also stroll along the roads.
 */
public final class VillagerGroups {
    private static final Random RAND = new Random();
    /** Ticks between group decisions for the same group. */
    private static final long DECISION_GAP = 500L;

    /** When each villager's group last made a decision (so a group doesn't keep deciding). */
    private static final Map<UUID, Long> decided = new HashMap<>();

    /** The group around a villager, worked out at most once a tick. */
    private record Cached(long at, List<Villager> members) {
    }

    private static final Map<UUID, Cached> cache = new HashMap<>();

    /** A few villagers relaxing together at the side of a street. */
    private static final class Hangout {
        final List<Villager> members = new ArrayList<>();
        final List<Vec3> slots = new ArrayList<>();
        final ServerLevel level;
        final long until;
        long chatAt;

        Hangout(ServerLevel level, long until) {
            this.level = level;
            this.until = until;
        }
    }

    private static final List<Hangout> hangouts = new ArrayList<>();
    private static final Set<UUID> hanging = new HashSet<>();
    /** Which way each roaming villager was last heading, so they keep going along a road. */
    private static final Map<UUID, Vec3> heading = new HashMap<>();

    private VillagerGroups() {
    }

    // ---- who is in a group -----------------------------------------------------------------------

    private static boolean enabled() {
        return ProneConfig.get().groups;
    }

    /** This villager and the neighbours it's standing with (itself first); just itself if it's alone. */
    public static List<Villager> party(Villager v) {
        if (!enabled() || !GroupRule.usable(v)) {
            return List.of(v);
        }
        long now = v.level().getGameTime();
        Cached c = cache.get(v.getUUID());
        if (c != null && c.at() == now) {
            return c.members();
        }
        List<Villager> pool = v.level().getEntitiesOfClass(Villager.class,
                v.getBoundingBox().inflate(GroupRule.SEARCH, 4.0D, GroupRule.SEARCH), GroupRule::usable);
        List<Villager> members = List.copyOf(GroupRule.cluster(v, pool));
        if (cache.size() > 400) {
            cache.clear();
        }
        cache.put(v.getUUID(), new Cached(now, members));
        return members;
    }

    /** "pair", "trio" or "quad" if this villager is in a group, otherwise null. */
    public static String sizeName(Villager v) {
        return GroupRule.sizeName(party(v).size());
    }

    static List<Villager> mates(Villager v) {
        List<Villager> out = new ArrayList<>(party(v));
        out.remove(v);
        return out;
    }

    /**
     * What the group as a whole thinks of you: the average of its members' opinions (a stranger counts as 0).
     * It's what the group's lines go by, so a pair where one likes you and one doesn't comes out in between.
     */
    public static int groupScore(List<Villager> party, Player player, long now) {
        int sum = 0;
        for (Villager m : party) {
            VillagerMemory memory = VillagerMemory.get(m);
            sum += memory.knows(player) ? memory.opinion(player, now).score : 0;
        }
        return Math.round((float) sum / party.size());
    }

    /**
     * Puts the whole group in one conversation with this player: the most recent conversation among its members
     * wins, a "not talking to you" from any of them applies to all, and everyone ends up with the same state.
     * Returns the first member's (now shared) conversation.
     */
    public static VillagerMemory.Conversation sync(List<Villager> party, Player player, long now) {
        VillagerMemory.Conversation mine = VillagerMemory.get(party.get(0)).conversation(player, now);
        if (party.size() < 2) {
            return mine;
        }
        VillagerMemory.Conversation best = mine;
        long ignore = mine.ignoreUntil;
        long bye = mine.goodbyeUntil;
        VillagerMemory.Conversation streak = mine;
        for (Villager m : party) {
            VillagerMemory.Conversation c = VillagerMemory.get(m).conversation(player, now);
            ignore = Math.max(ignore, c.ignoreUntil);
            bye = Math.max(bye, c.goodbyeUntil);
            if (c.exchanges > 0 && (best.exchanges == 0 || c.lastAt > best.lastAt)) {
                best = c;
            }
            if (c.greetStreakAt > streak.greetStreakAt) {
                streak = c;
            }
        }
        if (best != mine) {
            mine.copyFrom(best);
        }
        mine.ignoreUntil = ignore;
        mine.goodbyeUntil = bye;
        mine.greetStreak = streak.greetStreak;
        mine.greetStreakAt = streak.greetStreakAt;
        share(party, player, now);
        return mine;
    }

    /** Gives every member of the group the first member's conversation state (after it's changed). */
    public static void share(List<Villager> party, Player player, long now) {
        if (party.size() < 2) {
            return;
        }
        VillagerMemory.Conversation mine = VillagerMemory.get(party.get(0)).conversation(player, now);
        for (Villager m : party) {
            VillagerMemory.Conversation c = VillagerMemory.get(m).conversation(player, now);
            if (c != mine) {
                c.copyFrom(mine);
            }
        }
    }

    // ---- the tick ----------------------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t % 20 == 0) {
            scan(server);
        }
        if (t % 20 == 10) {
            upkeepHangouts(server);
        }
        if (t % 40 == 5) {
            for (ServerLevel level : server.getAllLevels()) {
                wander(level);
            }
        }
        if (t % 2400 == 0 && decided.size() > 400) {
            decided.clear();
        }
    }

    /** Monsters turning up near a group make it decide (stand together, or run). */
    private static void scan(MinecraftServer server) {
        if (!enabled()) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            Set<Villager> pool = new HashSet<>();
            for (ServerPlayer player : level.players()) {
                pool.addAll(level.getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(48.0D),
                        GroupRule::usable));
            }
            Set<Villager> done = new HashSet<>();
            long now = level.getGameTime();
            for (Villager v : pool) {
                if (done.contains(v)) {
                    continue;
                }
                List<Villager> party = party(v);
                done.addAll(party);
                if (party.size() < 2 || now - lastDecision(party) < DECISION_GAP) {
                    continue;
                }
                if (!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                        v.getBoundingBox().inflate(9.0D), e -> e instanceof Enemy && e.isAlive()).isEmpty()) {
                    decide(v, null, "monster", false, now);
                }
            }
        }
    }

    private static long lastDecision(List<Villager> party) {
        long at = Long.MIN_VALUE / 2;
        for (Villager m : party) {
            at = Math.max(at, decided.getOrDefault(m.getUUID(), Long.MIN_VALUE / 2));
        }
        return at;
    }

    // ---- memory: neighbours talk ---------------------------------------------------------------------

    /**
     * What happened to one villager gets around its group: they remember you were rude (or kind) to their friend.
     * Something nasty also rubs off a little on how they feel about you. (When you talk to a group, all of them
     * hear it directly, so this is for what one villager saw: a hit.)
     */
    static void gossip(Villager source, Player player, int delta, boolean bad, long now) {
        for (Villager m : mates(source)) {
            VillagerMemory.Opinion o = VillagerMemory.get(m).opinion(player, now);
            VillagerMemory.gossip(o, now, bad);
            if (bad && delta <= -2) {
                VillagerMemory.change(o, -1);
            }
        }
    }

    // ---- talking as a group --------------------------------------------------------------------------

    /**
     * After the villager you spoke to answers: the rest of the group joins in, one after another, each in their
     * own voice (backing it up if you were rude), and if you've made them annoyed or worse, the group decides
     * what to do about you. A bigger group says more, and says it more readily when you're being rude.
     */
    static void afterReply(Villager speaker, List<Villager> party, ServerPlayer player, boolean antagonized,
                           String topic, String mood, long now) {
        List<Villager> mates = new ArrayList<>(party);
        mates.remove(speaker);
        if (mates.isEmpty()) {
            return;
        }
        if (mood.equals("furious")) {
            decide(speaker, player, "player", false, now);
            return;
        }
        // Annoyed enough to settle it as a group: their decision is what they say next, instead of chiming in.
        if (antagonized && mood.equals("annoyed") && decide(speaker, player, "player", false, now)) {
            return;
        }
        boolean opener = topic.equals("hello") || topic.equals("how_are_you");
        double first = antagonized ? 0.92D : opener ? 0.82D : 0.62D;
        double more = antagonized ? 0.55D : opener ? 0.5D : 0.3D;
        int extras = RAND.nextDouble() < first ? 1 : 0;
        for (int i = 1; i < mates.size() && extras >= i; i++) {
            if (RAND.nextDouble() < more) {
                extras++;
            }
        }
        java.util.Collections.shuffle(mates, RAND);
        String chorus = topic.equals("interrupt") ? "g_interrupt" : antagonized ? "backup"
                : topic.equals("goodbye") ? "g_bye" : "chime";
        for (int i = 0; i < extras; i++) {
            VillagerChat.speakTopic(mates.get(i), player, chorus, null,
                    VillagerChat.REPLY_DELAY + 26 * (i + 1) + RAND.nextInt(10));
        }
    }

    private static int courage(Villager v) {
        int c = switch (VillagerMemory.personality(v)) {
            case "proud" -> 3;
            case "grumpy", "cheerful" -> 2;
            case "chatty" -> 1;
            default -> 0;
        };
        String job = VillagerChat.job(v);
        if (job.equals("armorer") || job.equals("weaponsmith") || job.equals("butcher") || job.equals("toolsmith")) {
            c++;
        }
        return c;
    }

    private static int threatOf(ServerPlayer player, boolean hit) {
        int threat = 1;
        for (String tag : VillagerChat.held(player.getMainHandItem())) {
            switch (tag) {
                case "sword_netherite", "sword_diamond" -> threat = Math.max(threat, 4);
                case "sword", "axe", "bow" -> threat = Math.max(threat, 3);
                case "explosive" -> threat = Math.max(threat, 5);
                default -> {
                }
            }
        }
        if (player.getArmorValue() >= 12) {
            threat++;
        }
        return threat + (hit ? 1 : 0);
    }

    /**
     * The group decides what to do about a threat (you, or monsters): stand firm, stand together and call for
     * help, back down, or run. It depends on how brave the group is as a whole against how scary the threat is.
     * Each decision is a line from the one who speaks first, an answer from a neighbour, and then they act on it.
     */
    static boolean decide(Villager trigger, ServerPlayer player, String cause, boolean hit, long now) {
        if (!enabled()) {
            return false;
        }
        List<Villager> members = party(trigger);
        if (members.size() < 2 || now - lastDecision(members) < DECISION_GAP) {
            return false;
        }
        int threat = cause.equals("player") && player != null ? threatOf(player, hit) : monsterThreat(members.get(0));
        int courage = 0;
        Villager lead = members.get(0);
        for (Villager m : members) {
            int c = courage(m);
            courage += c;
            if (c > courage(lead)) {
                lead = m;
            }
        }
        boolean golem = !members.get(0).level().getEntitiesOfClass(IronGolem.class,
                members.get(0).getBoundingBox().inflate(16.0D), Entity::isAlive).isEmpty();
        courage += golem ? 2 : 0;
        int margin = courage - threat;
        String decision = margin >= 5 && members.size() >= 3 ? "rally" : margin >= 1 ? "standup"
                : margin >= -2 ? "backdown" : "run";
        for (Villager m : members) {
            decided.put(m.getUUID(), now);
        }
        Villager answerer = members.get(RAND.nextInt(members.size()));
        for (int tries = 0; answerer == lead && tries < 6; tries++) {
            answerer = members.get(RAND.nextInt(members.size()));
        }
        VillagerChat.speakTopic(lead, player, "g_" + decision, cause, 45);
        if (answerer != lead) {
            VillagerChat.speakTopic(answerer, player, "g_" + decision + "_reply", cause, 80);
        }
        Vec3 from = player != null && cause.equals("player") ? player.position() : centroid(members);
        if (decision.equals("run") || decision.equals("backdown")) {
            // the conversation is over: they let go of you and go (a retreat takes a while to forgive)
            VillagerChat.releaseTalk(members, cause.equals("player") ? player : null,
                    decision.equals("run") ? 500L : 260L);
        }
        for (Villager m : members) {
            switch (decision) {
                case "run" -> go(m, from, 16, 0.85F);
                case "backdown" -> go(m, from, 6, 0.55F);
                default -> {
                    m.getNavigation().stop();
                    if (player != null && cause.equals("player")) {
                        m.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(player, true));
                    }
                }
            }
        }
        if (decision.equals("rally") && player != null && cause.equals("player")) {
            VillagerMemory memory = VillagerMemory.get(lead);
            VillagerChat.callGolem(lead, player, memory, VillagerChat.facts(player, lead,
                    memory.opinion(player, now), false, now, VillagerMemory.personality(lead), null), now);
        }
        return true;
    }

    private static Vec3 centroid(List<Villager> members) {
        double x = 0;
        double y = 0;
        double z = 0;
        for (Villager m : members) {
            x += m.getX();
            y += m.getY();
            z += m.getZ();
        }
        return new Vec3(x / members.size(), y / members.size(), z / members.size());
    }

    private static int monsterThreat(Villager v) {
        int n = v.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                v.getBoundingBox().inflate(10.0D), e -> e instanceof Enemy && e.isAlive()).size();
        return Math.min(6, 1 + 2 * n);
    }

    private static void go(Villager v, Vec3 from, int dist, float speed) {
        Vec3 away = DefaultRandomPos.getPosAway(v, dist, 7, from);
        if (away != null) {
            v.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(away, speed, 0));
        }
    }

    // ---- wandering the roads and hanging out ------------------------------------------------------------

    private static boolean isRoad(Block b) {
        return b == Blocks.DIRT_PATH || b == Blocks.GRAVEL || b == Blocks.COBBLESTONE
                || b == Blocks.MOSSY_COBBLESTONE || b == Blocks.COBBLED_DEEPSLATE || b == Blocks.STONE_BRICKS
                || b == Blocks.POLISHED_ANDESITE || b == Blocks.SMOOTH_STONE || b == Blocks.TERRACOTTA;
    }

    private static BlockPos ground(ServerLevel level, int x, int z) {
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
    }

    /** An idle villager with nothing better to do: not asleep, working, trading, talking or a baby. */
    private static boolean idle(Villager v) {
        return v.isAlive() && !v.isBaby() && !v.isSleeping() && v.getTradingPlayer() == null
                && !(v instanceof ShadyVillager) && !hanging.contains(v.getUUID()) && !VillagerChat.talkingTo(v)
                && v.getBrain().isActive(Activity.IDLE) && !v.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET);
    }

    /** A road block roughly in the direction the villager was heading, within reach. */
    private static BlockPos findRoad(ServerLevel level, Villager v) {
        Vec3 dir = heading.get(v.getUUID());
        BlockPos best = null;
        double bestScore = -9;
        for (int i = 0; i < 18; i++) {
            int x = v.getBlockX() + RAND.nextInt(25) - 12;
            int z = v.getBlockZ() + RAND.nextInt(25) - 12;
            BlockPos p = ground(level, x, z);
            if (!isRoad(level.getBlockState(p).getBlock()) || Math.abs(p.getY() - v.getBlockY()) > 3) {
                continue;
            }
            double dx = p.getX() - v.getX();
            double dz = p.getZ() - v.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 4.0D) {
                continue;
            }
            double score = RAND.nextDouble() * 0.6D;
            if (dir != null) {
                score += (dx * dir.x + dz * dir.z) / len;
            }
            if (score > bestScore) {
                bestScore = score;
                best = p;
            }
        }
        return best;
    }

    /** A spot just off the road (a verge) beside this road block, where a few villagers can stand and talk. */
    private static BlockPos findVerge(ServerLevel level, BlockPos road) {
        int[][] around = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {3, 1}, {-3, -1}, {1, 3}, {-1, -3}};
        int start = RAND.nextInt(around.length);
        for (int i = 0; i < around.length; i++) {
            int[] o = around[(start + i) % around.length];
            BlockPos p = ground(level, road.getX() + o[0], road.getZ() + o[1]);
            if (!isRoad(level.getBlockState(p).getBlock()) && level.getBlockState(p).isSolid()
                    && level.getBlockState(p.above()).isAir() && level.getBlockState(p.above(2)).isAir()
                    && Math.abs(p.getY() - road.getY()) <= 1) {
                return p;
            }
        }
        return null;
    }

    private static boolean calm(ServerLevel level) {
        long time = level.getDayTime() % 24000L;
        return time < 11000L && !level.isRaining();
    }

    /** Every couple of seconds: some idle villagers set off along a road, and now and then a few go and hang out. */
    private static void wander(ServerLevel level) {
        ProneConfig cfg = ProneConfig.get();
        if ((!cfg.roaming && !cfg.groups) || !calm(level)) {
            return;
        }
        int started = 0;
        Set<Villager> pool = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            pool.addAll(level.getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(40.0D),
                    VillagerGroups::idle));
        }
        List<Villager> list = new ArrayList<>(pool);
        java.util.Collections.shuffle(list, RAND);
        double hangChance = cfg.groupFrequency / 30000.0D;
        for (Villager v : list) {
            if (started >= 4) {
                break;
            }
            if (cfg.groups && RAND.nextDouble() < hangChance && startHangout(level, v, list)) {
                started++;
                continue;
            }
            if (cfg.roaming && RAND.nextDouble() < 0.10D) {
                BlockPos road = findRoad(level, v);
                if (road != null && v.getNavigation().createPath(road, 1) != null) {
                    heading.put(v.getUUID(), new Vec3(road.getX() - v.getX(), 0, road.getZ() - v.getZ()).normalize());
                    v.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                            new WalkTarget(Vec3.atBottomCenterOf(road.above()), 0.45F, 1));
                    started++;
                }
            }
        }
        if (heading.size() > 400) {
            heading.clear();
        }
    }

    private static boolean startHangout(ServerLevel level, Villager host, List<Villager> idlePool) {
        BlockPos road = findRoad(level, host);
        BlockPos spot = road == null ? null : findVerge(level, road);
        if (spot == null) {
            return false;
        }
        int want = 2 + (RAND.nextInt(100) < 35 ? 1 : 0) + (RAND.nextInt(100) < 12 ? 1 : 0);
        List<Villager> crew = new ArrayList<>();
        crew.add(host);
        List<Villager> others = new ArrayList<>(idlePool);
        others.remove(host);
        others.removeIf(o -> o.distanceToSqr(host) > 16.0D * 16.0D || o.level() != host.level());
        others.sort((a, b) -> Double.compare(a.distanceToSqr(host), b.distanceToSqr(host)));
        for (Villager o : others) {
            if (crew.size() >= want) {
                break;
            }
            crew.add(o);
        }
        if (crew.size() < 2 || host.getNavigation().createPath(spot, 2) == null) {
            return false;
        }
        Hangout h = new Hangout(level, level.getGameTime() + 1500L + RAND.nextInt(2100));
        Vec3 centre = Vec3.atBottomCenterOf(spot.above());
        for (int i = 0; i < crew.size(); i++) {
            double angle = i * 2.0D * Math.PI / crew.size() + RAND.nextDouble() * 0.5D;
            h.members.add(crew.get(i));
            h.slots.add(centre.add(Math.cos(angle) * 1.3D, 0, Math.sin(angle) * 1.3D));
            hanging.add(crew.get(i).getUUID());
        }
        h.chatAt = level.getGameTime() + 100L;
        hangouts.add(h);
        for (int i = 0; i < h.members.size(); i++) {
            h.members.get(i).getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                    new WalkTarget(h.slots.get(i), 0.5F, 1));
        }
        return true;
    }

    private static void end(Hangout h) {
        for (Villager m : h.members) {
            hanging.remove(m.getUUID());
        }
    }

    private static void upkeepHangouts(MinecraftServer server) {
        java.util.Iterator<Hangout> it = hangouts.iterator();
        while (it.hasNext()) {
            Hangout h = it.next();
            long now = h.level.getGameTime();
            h.members.removeIf(m -> {
                boolean gone = !m.isAlive() || m.isRemoved() || VillagerChat.talkingTo(m) || m.isSleeping();
                if (gone) {
                    hanging.remove(m.getUUID());
                }
                return gone;
            });
            boolean danger = !h.members.isEmpty() && !h.level.getEntitiesOfClass(
                    net.minecraft.world.entity.LivingEntity.class, h.members.get(0).getBoundingBox().inflate(10.0D),
                    e -> e instanceof Enemy && e.isAlive()).isEmpty();
            if (h.members.size() < 2 || now > h.until || danger || !calm(h.level) || !enabled()) {
                end(h);
                it.remove();
                continue;
            }
            int arrived = 0;
            for (int i = 0; i < h.members.size(); i++) {
                Villager m = h.members.get(i);
                Vec3 slot = h.slots.get(Math.min(i, h.slots.size() - 1));
                if (m.position().distanceToSqr(slot) > 2.5D * 2.5D) {
                    m.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(slot, 0.5F, 1));
                } else {
                    arrived++;
                    m.getNavigation().stop();
                    m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                    Villager mate = h.members.get(RAND.nextInt(h.members.size()));
                    if (mate != m && RAND.nextInt(3) == 0) {
                        m.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(mate, true));
                    }
                }
            }
            // Overheard chatter, now and then, only if someone's close enough to hear it
            if (arrived >= 2 && now >= h.chatAt) {
                h.chatAt = now + 400L + RAND.nextInt(500);
                Villager speaker = h.members.get(RAND.nextInt(h.members.size()));
                boolean heard = false;
                for (ServerPlayer p : h.level.players()) {
                    heard |= p.distanceToSqr(speaker) < 14.0D * 14.0D;
                }
                if (heard && VillagerChat.speakTopic(speaker, null, "hangout", null, 2)) {
                    Villager other = h.members.get(RAND.nextInt(h.members.size()));
                    if (other != speaker) {
                        VillagerChat.speakTopic(other, null, "hangout_reply", null, 50);
                    }
                }
            }
        }
    }
}
