package com.pronemod;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;

/**
 * Now and then a villager who likes you (or has heard good things) comes up and talks first, instead of always
 * waiting to be spoken to. Rare on purpose: once in a while per villager, never to someone sneaking, fighting or
 * already talking, and never more than one at a time per player.
 */
public final class Approach {
    private static final int EVERY = 40;
    private static final long PER_VILLAGER = 12000L;
    private static final long PER_PLAYER = 2400L;
    private static final Random RAND = new Random();
    private static final Map<String, Long> lastFor = new HashMap<>();

    private Approach() {
    }

    public static void tick(MinecraftServer server) {
        if (!ProneConfig.get().villagersApproach || server.getTickCount() % EVERY != 11) {
            return;
        }
        ServerLevel level = server.overworld();
        long now = level.getGameTime();
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || p.isShiftKeyDown() || p.isSleeping() || p.getLastHurtByMobTimestamp() + 200 > p.tickCount
                    || p.getLastHurtMobTimestamp() + 200 > p.tickCount) {
                continue;
            }
            Long pLast = lastFor.get(p.getStringUUID());
            if (pLast != null && now - pLast < PER_PLAYER) {
                continue;
            }
            for (Villager v : level.getEntitiesOfClass(Villager.class, p.getBoundingBox().inflate(5.0D, 2.0D, 5.0D),
                    x -> x.isAlive() && !x.isBaby() && !(x instanceof ShadyVillager) && !x.isSleeping()
                            && x.hasLineOfSight(p))) {
                String key = v.getStringUUID() + p.getStringUUID();
                Long vLast = lastFor.get(key);
                if (vLast != null && now - vLast < PER_VILLAGER) {
                    continue;
                }
                VillagerMemory.Opinion o = VillagerMemory.get(v).opinion(p, now);
                boolean likes = o.score >= VillagerMemory.FRIENDLY;
                Gossip.News heard = Gossip.heard(o, now);
                boolean goodWord = heard != null && !heard.bad();
                // a 2-second check: about one chance in 60 for a friend, in 120 for a good word
                if (!(likes && RAND.nextInt(60) == 0) && !(goodWord && RAND.nextInt(120) == 0)) {
                    continue;
                }
                lastFor.put(key, now);
                if (VillagerChat.approach(v, p, now)) {
                    lastFor.put(p.getStringUUID(), now);
                    break;
                }
            }
        }
        if (lastFor.size() > 4096) {
            lastFor.entrySet().removeIf(e -> now - e.getValue() > PER_VILLAGER);
        }
    }
}
