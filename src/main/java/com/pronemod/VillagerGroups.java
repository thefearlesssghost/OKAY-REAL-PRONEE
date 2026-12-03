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
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Villagers in small groups. Two to four villagers close together count as a group (usually a pair; a quartet is
 * rare). A group has its own way of talking: a neighbour backs you up or chimes in, and when things get tense the
 * group decides together whether to stand firm, back down or run. Neighbours also gossip about how you treated
 * one of them.
 *
 * Groups form on their own and through "hangouts": now and then a few idle villagers wander out to the side of
 * a street and relax there together for a minute or two. Idle villagers also stroll along the roads.
 */
public final class VillagerGroups {
    private static final Random RAND = new Random();
    /** Villagers this close (blocks) belong together. */
    private static final double LINK = 4.0D;
    private static final int MAX_GROUP = 4;
    /** Ticks between group decisions for the same group. */
    private static final long DECISION_GAP = 500L;

    /** A cluster of villagers. */
    static final class Group {
        final List<Villager> members;
        long decidedAt = Long.MIN_VALUE / 2;

        Group(List<Villager> members) {
            this.members = members;
        }
    }

    private static final Map<UUID, Group> groups = new HashMap<>();
    private static final Map<UUID, Long> decided = new HashMap<>();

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

    /** "pair", "trio" or "quad" if this villager is in a group, otherwise null. */
    public static String sizeName(Villager v) {
        if (!enabled()) {
            return null;
        }
        Group g = groups.get(v.getUUID());
        if (g == null) {
            return null;
        }
        int n = alive(g).size();
        return n >= 4 ? "quad" : n == 3 ? "trio" : n == 2 ? "pair" : null;
    }

    private static List<Villager> alive(Group g) {
        List<Villager> out = new ArrayList<>();
        for (Villager m : g.members) {
            if (m.isAlive() && !m.isRemoved()) {
                out.add(m);
            }
        }
        return out;
    }

    static List<Villager> mates(Villager v) {
        List<Villager> out = new ArrayList<>();
        Group g = enabled() ? groups.get(v.getUUID()) : null;
        if (g != null) {
            for (Villager m : alive(g)) {
                if (m != v) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    // ---- the tick ----------------------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t % 20 == 0) {
            detect(server);
            monsters(server);
        }
        if (t % 20 == 10) {
            upkeepHangouts(server);
        }
        if (t % 40 == 5) {
            for (ServerLevel level : server.getAllLevels()) {
                wander(level);
            }
        }
    }

    /** Groups villagers by who's standing near whom (nearest four if a crowd). */
    private static void detect(MinecraftServer server) {
        groups.clear();
        if (!enabled()) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            Set<Villager> pool = new HashSet<>();
            for (ServerPlayer player : level.players()) {
                pool.addAll(level.getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(48.0D),
                        v -> v.isAlive() && !(v instanceof ShadyVillager)));
            }
            Set<Villager> done = new HashSet<>();
            for (Villager seed : pool) {
                if (done.contains(seed)) {
                    continue;
                }
                List<Villager> cluster = new ArrayList<>();
                List<Villager> queue = new ArrayList<>();
                queue.add(seed);
                done.add(seed);
                while (!queue.isEmpty()) {
                    Villager cur = queue.remove(queue.size() - 1);
                    cluster.add(cur);
                    for (Villager other : pool) {
                        if (!done.contains(other) && other.distanceToSqr(cur) <= LINK * LINK
                                && Math.abs(other.getY() - cur.getY()) < 3.0D) {
                            done.add(other);
                            queue.add(other);
                        }
                    }
                }
                if (cluster.size() < 2) {
                    continue;
                }
                if (cluster.size() > MAX_GROUP) {
                    cluster.sort((a, b) -> Double.compare(a.distanceToSqr(seed), b.distanceToSqr(seed)));
                    cluster = new ArrayList<>(cluster.subList(0, MAX_GROUP));
                }
                Group g = new Group(cluster);
                for (Villager m : cluster) {
                    g.decidedAt = Math.max(g.decidedAt, decided.getOrDefault(m.getUUID(), Long.MIN_VALUE / 2));
                    groups.put(m.getUUID(), g);
                }
            }
        }
        decided.values().removeIf(at -> at < 0);
    }

    // ---- memory: neighbours talk ---------------------------------------------------------------------

    /**
     * What happened to one villager gets around its group: they remember you were rude (or kind) to their friend.
     * Something nasty also rubs off a little on how they feel about you.
     */
    static void gossip(Villager source, net.minecraft.world.entity.player.Player player, int delta, boolean bad,
                       long now) {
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
     * After a villager answers you: if it's in a group, a neighbour may add something (backing it up if you were
     * rude), and if you've made them annoyed or worse, the group decides what to do about you.
     */
    static void afterReply(Villager speaker, ServerPlayer player, boolean antagonized, String mood, long now) {
        List<Villager> mates = mates(speaker);
        if (mates.isEmpty() || mood.equals("furious")) {
            if (!mates.isEmpty()) {
                decide(speaker, player, "player", false, now);
            }
            return;
        }
        if (RAND.nextInt(100) < (antagonized ? 80 : 50)) {
            Villager chimer = mates.get(RAND.nextInt(mates.size()));
            VillagerChat.speakTopic(chimer, player, antagonized ? "backup" : "chime", null,
                    VillagerChat.REPLY_DELAY + 24);
        }
        if (antagonized && (mood.equals("annoyed"))) {
            decide(speaker, player, "player", false, now);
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
    static void decide(Villager trigger, ServerPlayer player, String cause, boolean hit, long now) {
        if (!enabled()) {
            return;
        }
        Group g = groups.get(trigger.getUUID());
        if (g == null || now - g.decidedAt < DECISION_GAP) {
            return;
        }
        List<Villager> members = alive(g);
        if (members.size() < 2) {
            return;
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
        g.decidedAt = now;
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

    /** Monsters turning up near a group make it decide (stand together, or run). */
    private static void monsters(MinecraftServer server) {
        if (!enabled()) {
            return;
        }
        Set<Group> seen = new HashSet<>();
        for (Group g : groups.values()) {
            if (!seen.add(g)) {
                continue;
            }
            Villager first = null;
            for (Villager m : alive(g)) {
                first = m;
                break;
            }
            if (first == null) {
                continue;
            }
            long now = first.level().getGameTime();
            if (now - g.decidedAt >= DECISION_GAP && !first.level().getEntitiesOfClass(
                    net.minecraft.world.entity.LivingEntity.class, first.getBoundingBox().inflate(9.0D),
                    e -> e instanceof Enemy && e.isAlive()).isEmpty()) {
                decide(first, null, "monster", false, now);
            }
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
