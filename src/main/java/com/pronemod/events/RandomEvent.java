package com.pronemod.events;

import com.pronemod.VillagerChat;
import java.util.Map;
import java.util.Random;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;

/**
 * One random event in progress. The villager at its centre carries the temporary "Event" tag for as long as the
 * event lasts: no routes, no group, and talking to it goes to the event first (so a beggar begs, a villager who
 * lost something asks about it). A new kind of event is a subclass plus lines in the bank.
 */
public abstract class RandomEvent {
    protected static final Random RAND = new Random();

    protected final Villager villager;
    protected final long startedAt;
    protected long endsAt;
    private boolean done;

    protected RandomEvent(Villager villager, long now, long lasts) {
        this.villager = villager;
        this.startedAt = now;
        this.endsAt = now + lasts;
    }

    /** A short name for the event kind ("beggar", "lost", "rude"). */
    public abstract String id();

    /** Extra facts the villager's lines are picked with (a scenario's tags lock its dialogue to it). */
    protected Map<String, String> extra() {
        return Map.of();
    }

    /** A second villager taking part (it carries the Event tag too), or null. */
    protected net.minecraft.world.entity.npc.Villager partner() {
        return null;
    }

    /** The player talked to the partner. Return true if the event took it. */
    protected boolean onPartnerTalk(ServerPlayer player, int action, long now) {
        return false;
    }

    /** Every half second or so. */
    protected abstract void tick(ServerLevel level, long now);

    /** The player greeted, antagonized or said goodbye to the event's villager. Return true if the event took it. */
    protected abstract boolean onTalk(ServerPlayer player, int action, long now);

    /** The event ran out of time on its own. */
    protected void timeUp(ServerLevel level, long now) {
    }

    /** The event is over (any way it ended): tidy up. */
    protected void cleanup(ServerLevel level) {
    }

    protected final void finish() {
        done = true;
    }

    final boolean done() {
        return done;
    }

    /** Keeps the villager where it is. */
    protected final void stay() {
        villager.getNavigation().stop();
        villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }

    protected final ServerPlayer nearest(ServerLevel level, double range) {
        return level.getNearestPlayer(villager, range) instanceof ServerPlayer sp && !sp.isSpectator() ? sp : null;
    }

    /** The villager says something to a player. */
    protected final void say(ServerPlayer player, String topic, Map<String, String> subs, int delay) {
        VillagerChat.lookAt(villager, player);
        VillagerChat.speakWith(villager, player, topic, extra(), delay, false, subs);
    }

    /** The villager says something for anyone near to overhear (about a player, or nobody). */
    protected final void murmur(ServerPlayer about, String topic, Map<String, String> subs) {
        VillagerChat.speakWith(villager, about, topic, extra(), 0, true, subs);
    }

    /** Your standing with this villager changes. */
    protected final void favor(ServerPlayer player, int by) {
        long now = villager.level().getGameTime();
        com.pronemod.VillagerMemory.change(com.pronemod.VillagerMemory.get(villager).opinion(player, now), by);
    }
}
