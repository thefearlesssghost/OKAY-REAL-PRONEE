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
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import com.pronemod.ProneMod;
import com.pronemod.ShadyOpenPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * The Greet (G) and Antagonize (H) keys, and the talk popup.
 *
 * Face a villager within your normal entity reach (the same reach as trading with it) and tap shift: the talk
 * menu opens in the bottom-right corner. Tap shift again, or walk out of reach, and it goes away. While you're
 * talking, your view is gently pulled toward the villager.
 */
public class ProneModClient implements ClientModInitializer {
    private static final String CATEGORY = "key.categories.pronemod";
    /** Within this many blocks of a villager, pressing G or H without one in reach tells you so. */
    public static final double HINT_RANGE = 15.0D;
    /** How often (ticks) to ask the server how the villager you're looking at feels about you. */
    private static final int MOOD_REFRESH = 40;
    /** How squarely you must face a villager to open its menu (cosine of the angle). */
    private static final double FACE_COS = Math.cos(Math.toRadians(30.0D));
    /** Extra reach (blocks) before an open menu closes because you walked away. */
    private static final double KEEP_REACH = 1.0D;
    /** The look pull: fraction of the gap closed per tick, with a cap (degrees per tick) and a dead zone. */
    private static final float PULL_YAW = 0.06F;
    private static final float PULL_PITCH = 0.04F;
    private static final float PULL_MAX = 1.2F;
    private static final float PULL_DEAD_ZONE = 1.5F;

    private static KeyMapping greetKey;
    private static KeyMapping antagonizeKey;
    private static KeyMapping goodbyeKey;
    private static KeyMapping pullKey;
    private static boolean pullEnabled = true;
    private static boolean warnedNoServerMod;
    /** The villager whose talk menu is open (null = no menu), and whether shift was down last tick. */
    private static Villager menuTarget;
    private static boolean wasShift;
    /** Until this game tick, you count as mid-conversation even before the server's mood update says so. */
    private static long engagedUntil;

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
        // Unbound by default: turns the gentle look pull on or off.
        pullKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.pull", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, CATEGORY));

        EntityRendererRegistry.register(ProneMod.SHADY, ShadyRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(ShadyOpenPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            if (client.screen instanceof ShadyScreen open && open.entityId() == payload.entityId()) {
                open.update(payload);
            } else {
                client.setScreen(new ShadyScreen(payload));
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(MoodPayload.TYPE, (payload, context) -> {
            moodFor = payload.entityId();
            mood = payload.mood();
            personality = payload.personality();
            state = payload.state();
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            Villager target = updateMenu(mc);
            TalkHud.tick(target);
            if (target != null) {
                askMood(mc, target);
                pull(mc, target);
            }
            while (pullKey.consumeClick()) {
                pullEnabled = !pullEnabled;
                if (mc.player != null) {
                    mc.player.displayClientMessage(
                            Component.translatable(pullEnabled ? "talk.pronemod.pull.on" : "talk.pronemod.pull.off"),
                            true);
                }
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
        if (action == TalkPayload.GOODBYE) {
            // Done talking: let go of the view right away, don't wait for the server's update.
            engagedUntil = 0L;
            if (target.getId() == moodFor) {
                state = MoodPayload.IDLE;
            }
        } else {
            engagedUntil = now + VillagerChat.REPLY_DELAY + 40L;
        }
        player.swing(InteractionHand.MAIN_HAND);
        ClientPlayNetworking.send(new TalkPayload(target.getId(), action));
        // Their mood may change once they answer: ask again shortly after.
        queriedAt = now - MOOD_REFRESH + VillagerChat.REPLY_DELAY + 5;
    }

    /**
     * Tapping shift opens the talk menu for the villager you're facing, and tapping it again closes it. The menu
     * also closes if the villager goes away or you walk out of reach. Returns the villager whose menu is open.
     */
    private static Villager updateMenu(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null || player.isSpectator()) {
            menuTarget = null;
            wasShift = player != null && player.isShiftKeyDown();
            return null;
        }
        boolean shift = player.isShiftKeyDown();
        boolean tapped = shift && !wasShift;
        wasShift = shift;
        if (menuTarget != null && (!menuTarget.isAlive() || menuTarget.isRemoved()
                || !player.canInteractWithEntity(menuTarget, KEEP_REACH))) {
            menuTarget = null; // walked away
        }
        if (tapped) {
            menuTarget = menuTarget != null ? null : facing(mc);
        }
        return menuTarget;
    }

    /** The villager you're facing most squarely, within your entity reach and in sight, or null. */
    private static Villager facing(Minecraft mc) {
        LocalPlayer player = mc.player;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Villager best = null;
        double bestCos = -2.0D;
        AABB around = player.getBoundingBox().inflate(8.0D);
        for (Villager v : mc.level.getEntitiesOfClass(Villager.class, around, Entity::isAlive)) {
            if (!player.canInteractWithEntity(v, 0.0D)) {
                continue;
            }
            Vec3 to = v.position().add(0.0D, v.getBbHeight() * 0.6D, 0.0D).subtract(eye);
            double len = to.length();
            if (len < 1.0E-3D) {
                continue;
            }
            double cos = look.dot(to) / len;
            if (cos >= FACE_COS && cos > bestCos && player.hasLineOfSight(v)) {
                bestCos = cos;
                best = v;
            }
        }
        return best;
    }

    /**
     * While the menu is open and you're talking to the villager, your view drifts gently toward it. It's a nudge, not a lock:
     * a small dead zone leaves you free to look around, and turning well away drops the villager and the pull.
     */
    private static void pull(Minecraft mc, Villager target) {
        LocalPlayer player = mc.player;
        if (!pullEnabled || player == null || mc.level == null
                || !(inConversation(target) || mc.level.getGameTime() < engagedUntil)) {
            return;
        }
        Vec3 d = target.position().add(0.0D, target.getBbHeight() * 0.75D, 0.0D).subtract(player.getEyePosition());
        double flat = Math.sqrt(d.x * d.x + d.z * d.z);
        float wantYaw = (float) (Mth.atan2(d.z, d.x) * 180.0D / Math.PI) - 90.0F;
        float wantPitch = (float) -(Mth.atan2(d.y, flat) * 180.0D / Math.PI);
        float dyaw = Mth.wrapDegrees(wantYaw - player.getYRot());
        float dpitch = wantPitch - player.getXRot();
        if (Math.abs(dyaw) > PULL_DEAD_ZONE) {
            player.setYRot(player.getYRot() + Mth.clamp(dyaw * PULL_YAW, -PULL_MAX, PULL_MAX));
        }
        if (Math.abs(dpitch) > PULL_DEAD_ZONE) {
            player.setXRot(Mth.clamp(player.getXRot() + Mth.clamp(dpitch * PULL_PITCH, -PULL_MAX, PULL_MAX),
                    -90.0F, 90.0F));
        }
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
