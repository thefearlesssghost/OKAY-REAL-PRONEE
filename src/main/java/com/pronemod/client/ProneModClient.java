package com.pronemod.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.pronemod.MoodPayload;
import com.pronemod.MoodQueryPayload;
import com.pronemod.TalkPayload;
import com.pronemod.VillagerChat;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import org.lwjgl.glfw.GLFW;

/**
 * The Greet (G) and Antagonize (H) keys, and the talk popup.
 *
 * You talk to the villager your crosshair is on, as long as it's within your normal entity reach (the same reach
 * as trading with it). While you're looking at one, the popup shows in the bottom-right corner.
 */
public class ProneModClient implements ClientModInitializer {
    private static final String CATEGORY = "key.categories.pronemod";
    /** Within this many blocks of a villager, pressing G or H without one in reach tells you so. */
    public static final double HINT_RANGE = 15.0D;
    /** How often (ticks) to ask the server how the villager you're looking at feels about you. */
    private static final int MOOD_REFRESH = 40;

    private static KeyMapping greetKey;
    private static KeyMapping antagonizeKey;
    private static KeyMapping goodbyeKey;
    private static boolean warnedNoServerMod;

    private static long lastPress = Long.MIN_VALUE / 2;
    private static int lastPressAction;

    private static int moodFor = -1;
    private static String mood;
    private static String personality;
    private static int state;
    private static int queriedFor = -1;
    private static long queriedAt = Long.MIN_VALUE / 2;

    @Override
    public void onInitializeClient() {
        greetKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.greet", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));
        antagonizeKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.antagonize", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY));
        goodbyeKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.goodbye", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, CATEGORY));

        ClientPlayNetworking.registerGlobalReceiver(MoodPayload.TYPE, (payload, context) -> {
            moodFor = payload.entityId();
            mood = payload.mood();
            personality = payload.personality();
            state = payload.state();
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            Villager target = targetVillager(mc);
            TalkHud.tick(target);
            if (target != null) {
                askMood(mc, target);
            }
            while (greetKey.consumeClick()) {
                talk(mc, target, TalkPayload.GREET);
            }
            while (antagonizeKey.consumeClick()) {
                talk(mc, target, TalkPayload.ANTAGONIZE);
            }
            while (goodbyeKey.consumeClick()) {
                // Goodbye only means something mid-conversation; otherwise B stays free for other mods.
                if (target != null && inConversation(target)) {
                    talk(mc, target, TalkPayload.GOODBYE);
                }
            }
        });

        HudRenderCallback.EVENT.register(TalkHud::render);
    }

    /** Greet, antagonize or say goodbye to the villager you're looking at. */
    private static void talk(Minecraft mc, Villager target, int action) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        if (!ClientPlayNetworking.canSend(TalkPayload.TYPE)) {
            if (!warnedNoServerMod) {
                warnedNoServerMod = true;
                player.displayClientMessage(Component.translatable("talk.pronemod.noserver"), true);
            }
            return;
        }
        if (target == null) {
            // Only bother you about it when there's actually a villager around (within 15 blocks).
            if (villagerNearby(mc, player)) {
                player.displayClientMessage(Component.translatable("talk.pronemod.nobody"), true);
            }
            return;
        }
        long now = mc.level.getGameTime();
        if (onCooldown(now)) {
            return;
        }
        lastPress = now;
        lastPressAction = action;
        player.swing(InteractionHand.MAIN_HAND);
        ClientPlayNetworking.send(new TalkPayload(target.getId(), action));
        // Their mood may change once they answer: ask again shortly after.
        queriedAt = now - MOOD_REFRESH + VillagerChat.REPLY_DELAY + 5;
    }

    /** The villager under your crosshair, if it's within your entity reach (vanilla already limits this). */
    private static Villager targetVillager(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return null;
        }
        if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Villager v && v.isAlive()
                && mc.player.canInteractWithEntity(v, 0.0D)) {
            return v;
        }
        return null;
    }

    private static void askMood(Minecraft mc, Villager target) {
        if (!ClientPlayNetworking.canSend(MoodQueryPayload.TYPE) || mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        if (queriedFor != target.getId() || now - queriedAt >= MOOD_REFRESH) {
            queriedFor = target.getId();
            queriedAt = now;
            ClientPlayNetworking.send(new MoodQueryPayload(target.getId()));
        }
    }

    private static boolean villagerNearby(Minecraft mc, LocalPlayer player) {
        AABB around = player.getBoundingBox().inflate(HINT_RANGE);
        double max = HINT_RANGE * HINT_RANGE;
        return !mc.level.getEntitiesOfClass(Villager.class, around,
                v -> v.isAlive() && v.distanceToSqr(player) <= max).isEmpty();
    }

    // ---- for the popup ----------------------------------------------------------------------------

    static KeyMapping greetKey() {
        return greetKey;
    }

    static KeyMapping antagonizeKey() {
        return antagonizeKey;
    }

    static boolean onCooldown(long now) {
        return now - lastPress < VillagerChat.COOLDOWN;
    }

    static long lastPressTick() {
        return lastPress;
    }

    static int lastPressAction() {
        return lastPressAction;
    }

    static KeyMapping goodbyeKey() {
        return goodbyeKey;
    }

    static boolean inConversation(Villager v) {
        return v.getId() == moodFor && state == MoodPayload.TALKING;
    }

    static boolean ignoringYou(Villager v) {
        return v.getId() == moodFor && state == MoodPayload.IGNORING;
    }

    /** "Grumpy · Neutral" for this villager, "Not talking" if it's ignoring you, or null if not known yet. */
    static String moodOf(Villager v) {
        if (v.getId() != moodFor || mood == null) {
            return null;
        }
        if (state == MoodPayload.IGNORING) {
            return Component.translatable("talk.pronemod.ignoring").getString();
        }
        String m = Component.translatable("talk.pronemod.mood." + mood).getString();
        if (personality == null || personality.isEmpty()) {
            return m;
        }
        return Component.translatable("talk.pronemod.personality." + personality).getString() + " \u00b7 " + m;
    }
}
