package com.pronemod;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.world.entity.npc.Villager;

/**
 * Who counts as a group. The server and the client both use this, so the group you see (and the prompt floating
 * over it) is the group you talk to: villagers standing within a few blocks of each other, chained together, four
 * at most (the nearest four to whoever you're looking at).
 */
public final class GroupRule {
    /** Villagers this close (blocks) belong together. */
    public static final double LINK = 4.0D;
    public static final int MAX_GROUP = 4;
    /** How far from a villager to look for neighbours (a chain of four can stretch a fair way). */
    public static final double SEARCH = 3.0D * LINK + 1.0D;

    private GroupRule() {
    }

    /** Whether a villager can be part of a group: alive, awake, and not the Shady Villager. */
    public static boolean usable(Villager v) {
        return v != null && v.isAlive() && !v.isRemoved() && !(v instanceof ShadyVillager) && !v.isSleeping();
    }

    /**
     * The group this villager is in: itself first, then its neighbours, nearest first. Just the villager if it's
     * alone. {@code pool} is every villager nearby (it may include the seed).
     */
    public static List<Villager> cluster(Villager seed, Collection<? extends Villager> pool) {
        List<Villager> out = new ArrayList<>();
        out.add(seed);
        if (!usable(seed)) {
            return out;
        }
        Set<Villager> seen = new HashSet<>();
        seen.add(seed);
        List<Villager> queue = new ArrayList<>();
        queue.add(seed);
        List<Villager> found = new ArrayList<>();
        while (!queue.isEmpty()) {
            Villager cur = queue.remove(queue.size() - 1);
            for (Villager other : pool) {
                if (!seen.contains(other) && usable(other) && other.distanceToSqr(cur) <= LINK * LINK
                        && Math.abs(other.getY() - cur.getY()) < 3.0D) {
                    seen.add(other);
                    queue.add(other);
                    found.add(other);
                }
            }
        }
        found.sort((a, b) -> Double.compare(a.distanceToSqr(seed), b.distanceToSqr(seed)));
        for (int i = 0; i < found.size() && out.size() < MAX_GROUP; i++) {
            out.add(found.get(i));
        }
        return out;
    }

    /** The member everything is keyed on (the one with the lowest id), so every viewer agrees on it. */
    public static Villager lead(List<Villager> group) {
        Villager lead = group.get(0);
        for (Villager v : group) {
            if (v.getId() < lead.getId()) {
                lead = v;
            }
        }
        return lead;
    }

    public static String sizeName(int n) {
        return n >= 4 ? "quad" : n == 3 ? "trio" : n == 2 ? "pair" : null;
    }
}
