package com.pronemod.events;

import com.pronemod.TalkPayload;
import com.pronemod.VillagerChat;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;

/**
 * A villager in a mood: for a minute or so they go up to their neighbours (and sometimes you) and are rude about
 * everything, and the neighbours answer. It's all bluster; nobody's opinion of anyone changes, except that a
 * wit who gets antagonized back respects it.
 */
public final class RudeEvent extends RandomEvent {
    private long nextInsult;
    private int insults;
    private final int limit = 4 + RAND.nextInt(3);

    public RudeEvent(Villager villager, long now) {
        super(villager, now, 2400L);
        this.nextInsult = now + 40L;
    }

    @Override
    public String id() {
        return "rude";
    }

    @Override
    protected void tick(ServerLevel level, long now) {
        if (insults >= limit) {
            ServerPlayer near = nearest(level, 18.0D);
            if (near != null) {
                murmur(near, "rude_end", Map.of());
            }
            finish();
            return;
        }
        Villager target = nearestNeighbour(level);
        ServerPlayer player = nearest(level, 14.0D);
        if (target == null && player == null) {
            return;
        }
        Object goal = target != null ? target : player;
        double d2 = target != null ? villager.distanceToSqr(target) : villager.distanceToSqr(player);
        if (d2 > 3.5D * 3.5D) {
            villager.getNavigation().moveTo((net.minecraft.world.entity.Entity) goal, 0.5D);
            return;
        }
        villager.getNavigation().stop();
        if (now < nextInsult) {
            return;
        }
        nextInsult = now + 180L + RAND.nextInt(120);
        insults++;
        if (player != null && (target == null || RAND.nextInt(100) < 35)) {
            villager.getLookControl().setLookAt(player, 30.0F, 30.0F);
            murmur(player, "rude_you", Map.of());
            return;
        }
        villager.getLookControl().setLookAt(target, 30.0F, 30.0F);
        murmur(player, "rude_insult", Map.of());
        if (RAND.nextInt(100) < 70) {
            target.getLookControl().setLookAt(villager, 30.0F, 30.0F);
            VillagerChat.speakWith(target, player, "rude_reply", Map.of(), 45, true, Map.of());
        }
    }

    private Villager nearestNeighbour(ServerLevel level) {
        List<Villager> near = level.getEntitiesOfClass(Villager.class, villager.getBoundingBox().inflate(12.0D, 4.0D,
                12.0D), v -> v != villager && v.isAlive() && !v.isBaby() && !(v instanceof com.pronemod.ShadyVillager)
                && !RandomEvents.tagged(v));
        Villager best = null;
        double bestD = Double.MAX_VALUE;
        for (Villager v : near) {
            double d = villager.distanceToSqr(v);
            if (d < bestD) {
                bestD = d;
                best = v;
            }
        }
        return best;
    }

    @Override
    protected boolean onTalk(ServerPlayer player, int action, long now) {
        if (action == TalkPayload.ANTAGONIZE) {
            say(player, "rude_back", Map.of(), 25);
            favor(player, 1);
            return true;
        }
        if (action == TalkPayload.GOODBYE) {
            say(player, "rude_bye", Map.of(), 25);
            return true;
        }
        say(player, "rude_greet", Map.of(), 25);
        return true;
    }
}
