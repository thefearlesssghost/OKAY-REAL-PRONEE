package com.pronemod.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.pronemod.GroupRule;
import com.pronemod.MoodPayload;
import com.pronemod.MoodQueryPayload;
import com.pronemod.ProneConfig;
import com.pronemod.TalkPayload;
import com.pronemod.VillagerChat;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import com.pronemod.ProneMod;
import com.pronemod.ShadyOpenPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.glfw.GLFW;

/**
 * Talking: face a villager within your normal entity reach (the same reach as trading with it) and hold the Talk
 * key (G). A key prompt floats beside the villager and a thin ring fills as you hold it; when it completes, the
 * talk menu opens in the bottom-right corner, with the Greet (H) and Antagonize (J) keys. Hold Talk again, or
 * walk out of reach, and it goes away. While you're talking, your view is gently pulled toward the villager.
 */
public class ProneModClient implements ClientModInitializer {
    private static final String CATEGORY = "key.categories.pronemod";
    /** Within this many blocks of a villager, pressing G or H without one in reach tells you so. */
    public static final double HINT_RANGE = 15.0D;
    /** How often (ticks) to ask the server how the villager you're looking at feels about you. */
    private static final int MOOD_REFRESH = 40;
    /** How squarely you must face a villager to talk to it (cosine of the angle). */
    private static final double FACE_COS = Math.cos(Math.toRadians(30.0D));
    /** A little looser for a group: facing anywhere near it counts, since it's a bigger target. */
    private static final double FACE_COS_GROUP = Math.cos(Math.toRadians(40.0D));
    /** Extra reach (blocks) before an open menu closes because you walked away. */
    private static final double KEEP_REACH = 1.0D;
    /** The look pull: fraction of the gap closed per tick, with a cap (degrees per tick) and a dead zone. */
    private static final float PULL_YAW = 0.06F;
    private static final float PULL_PITCH = 0.04F;
    private static final float PULL_MAX = 1.2F;
    private static final float PULL_DEAD_ZONE = 1.5F;

    /** How long (ticks) you hold the Talk key to open the menu (a setting). */
    static int holdTicksNeeded() {
        return ProneConfig.get().holdTicks;
    }

    private static KeyMapping talkKey;
    private static KeyMapping greetKey;
    private static KeyMapping antagonizeKey;
    private static KeyMapping goodbyeKey;
    private static KeyMapping pullKey;
    private static KeyMapping configKey;
    private static boolean openConfig;
    private static boolean warnedNoServerMod;
    /** The villager whose talk menu is open (null = no menu), and whether shift was down last tick. */
    private static Villager menuTarget;
    /** Holding the Talk key: on whom, for how many ticks, and whether this hold already did its job. */
    private static Villager holdTarget;
    private static int holdTicks;
    private static boolean holdSpent;
    private static int tickStep;
    /** The villager the key prompt floats beside right now (null = none). */
    private static Villager prompt;
    /** Until this game tick, you count as mid-conversation even before the server's mood update says so. */
    private static long engagedUntil;

    private static long lastPress = Long.MIN_VALUE / 2;
    private static int lastPressAction;

    private static int moodFor = -1;
    private static String mood;
    private static String personality;
    private static int state;
    /** How many villagers the server says are in the group it answered for (1 = alone). */
    private static int serverGroup;
    /** The villager you're looking at right now (a member of the group, if it's one). */
    private static Villager lookedAt;
    private static long clusterTick = -1;
    private static final Map<Integer, List<Villager>> clusters = new HashMap<>();
    private static int queriedFor = -1;
    private static long queriedAt = Long.MIN_VALUE / 2;

    @Override
    public void onInitializeClient() {
        talkKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.talk", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));
        greetKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.hello", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY));
        antagonizeKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.insult", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY));
        goodbyeKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.goodbye", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, CATEGORY));
        // Unbound by default: turns the gentle look pull on or off.
        pullKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.pull", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, CATEGORY));

        // Unbound by default: opens Prone's settings (so does the /pronemod command).
        configKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.pronemod.config", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, CATEGORY));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("pronemod").executes(ctx -> {
                    openConfig = true;
                    return 1;
                })));

        EntityRendererRegistry.register(ProneMod.SHADY, ShadyRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(ShadyOpenPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            if (client.screen instanceof ShadyScreen open && open.entityId() == payload.entityId()) {
                open.update(payload);
            } else {
                client.setScreen(new ShadyScreen(payload));
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(com.pronemod.LinePayload.TYPE,
                (payload, context) -> TalkCaptions.receive(context.client(), payload));

        ClientPlayNetworking.registerGlobalReceiver(MoodPayload.TYPE, (payload, context) -> {
            moodFor = payload.entityId();
            mood = payload.mood();
            personality = payload.personality();
            state = payload.state();
            serverGroup = payload.group();
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (configKey.consumeClick()) {
                openConfig = true;
            }
            if (openConfig && mc.screen == null) {
                openConfig = false;
                mc.setScreen(new ConfigScreen(null));
            }
            TalkCaptions.tick();
            Villager target = updateMenu(mc);
            TalkHud.tick(target);
            TalkPrompt.tick(prompt, holdProgress());
            while (talkKey.consumeClick()) {
                // the hold is read from the key's state; the clicks just need draining
            }
            if (target != null) {
                askMood(mc, target);
                pull(mc, target);
            } else if (prompt != null) {
                askMood(mc, prompt); // so the prompt knows if they're not talking to you
            }
            while (pullKey.consumeClick()) {
                ProneConfig.get().lookPull = !ProneConfig.get().lookPull;
                ProneConfig.save();
                if (mc.player != null) {
                    mc.player.displayClientMessage(
                            Component.translatable(ProneConfig.get().lookPull ? "talk.pronemod.pull.on"
                                    : "talk.pronemod.pull.off"),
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
                // Goodbye only means something just after talking; otherwise B stays free for other mods.
                if (target != null && canSayGoodbye(target)) {
                    talk(mc, target, TalkPayload.GOODBYE);
                }
            }
        });

        HudRenderCallback.EVENT.register(TalkHud::render);
        HudRenderCallback.EVENT.register(TalkPrompt::render);
        HudRenderCallback.EVENT.register(TalkCaptions::render);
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
                player.displayClientMessage(
                        Component.translatable("talk.pronemod.nobody", talkKey.getTranslatedKeyMessage()), true);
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
            if (moodIsFor(target)) {
                state = MoodPayload.IDLE;
            }
        } else {
            engagedUntil = now + VillagerChat.REPLY_DELAY + 40L;
        }
        player.swing(InteractionHand.MAIN_HAND);
        ClientPlayNetworking.send(new TalkPayload(spokenTo(target).getId(), action));
        // Their mood may change once they answer: ask again shortly after.
        queriedAt = now - MOOD_REFRESH + VillagerChat.REPLY_DELAY + 5;
    }

    /**
     * Holding the Talk key while facing a villager fills a ring beside it; when it's full the talk menu opens (or
     * closes, if it was open). The menu also closes if the villager goes away or you walk out of reach.
     * Returns the villager whose menu is open.
     */
    private static Villager updateMenu(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null || player.isSpectator()) {
            menuTarget = null;
            prompt = null;
            lookedAt = null;
            holdTarget = null;
            holdTicks = 0;
            holdSpent = player != null && talkKey.isDown();
            return null;
        }
        if (menuTarget != null && (!menuTarget.isAlive() || menuTarget.isRemoved()
                || !anyInReach(player, membersOf(menuTarget)))) {
            menuTarget = null; // walked away
        }
        boolean down = talkKey.isDown();
        lookedAt = facing(mc);
        // Villagers standing together are one target: whichever of them you look at, you're talking to the group.
        Villager aim = menuTarget != null ? menuTarget : lookedAt == null ? null : leadOf(lookedAt);
        if (down && !holdSpent && aim != null) {
            if (holdTarget != aim) {
                holdTarget = aim;
                holdTicks = 0;
            }
            holdTicks++;
            int step = holdTicks * 4 / holdTicksNeeded();
            if (step > tickStep && step < 4) {
                tickStep = step;
                sound(mc, SoundEvents.UI_BUTTON_CLICK, 0.8F + 0.12F * step);
            }
            if (holdTicks >= holdTicksNeeded()) {
                if (menuTarget == null && cantTalk(aim)) {
                    sound(mc, SoundEvents.NOTE_BLOCK_BASS, 0.7F);
                    player.displayClientMessage(membersOf(aim).size() > 1
                            ? Component.translatable("talk.pronemod.notalking.group")
                            : Component.translatable("talk.pronemod.notalking", aim.getDisplayName()), true);
                } else {
                    menuTarget = menuTarget != null ? null : aim;
                    sound(mc, SoundEvents.NOTE_BLOCK_CHIME, menuTarget != null ? 1.4F : 1.0F);
                }
                holdSpent = true; // let go before holding again
                holdTicks = 0;
                holdTarget = null;
            }
        } else {
            if (!down) {
                holdSpent = false;
            }
            holdTicks = Math.max(0, holdTicks - 3);
            if (holdTicks == 0) {
                holdTarget = null;
                tickStep = 0;
            }
        }
        // The prompt floats beside whoever you could talk to; once the menu is open it only shows while you hold.
        prompt = !ProneConfig.get().talkPrompt ? null : menuTarget == null ? aim : (holdTicks > 0 ? menuTarget : null);
        return menuTarget;
    }

    /** Quiet UI sounds (a setting): clicks as the ring fills, a chime when it completes, a low note for "no". */
    private static void sound(Minecraft mc, net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> event,
                              float pitch) {
        if (ProneConfig.get().tickSounds) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch));
        }
    }

    /** They've stopped talking to you, or they're furious and running: no point opening the menu. */
    static boolean cantTalk(Villager v) {
        return ignoringYou(v) || (moodIsFor(v) && "furious".equals(mood));
    }

    // ---- groups: villagers standing together are one thing to talk to ---------------------------------

    /** The villager and the neighbours it stands with (itself first), the same group the server works out. */
    static List<Villager> membersOf(Villager v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !ProneConfig.get().groups || (v.getId() == moodFor && serverGroup == 1)) {
            return List.of(v);
        }
        long t = mc.level.getGameTime();
        if (t != clusterTick) {
            clusters.clear();
            clusterTick = t;
        }
        List<Villager> out = clusters.get(v.getId());
        if (out == null) {
            List<Villager> pool = mc.level.getEntitiesOfClass(Villager.class,
                    v.getBoundingBox().inflate(GroupRule.SEARCH, 4.0D, GroupRule.SEARCH), GroupRule::usable);
            out = List.copyOf(GroupRule.cluster(v, pool));
            clusters.put(v.getId(), out);
        }
        return out;
    }

    /** The member a group is keyed on: the same villager whichever of them you look at. */
    static Villager leadOf(Villager v) {
        List<Villager> members = membersOf(v);
        return members.size() > 1 ? GroupRule.lead(members) : v;
    }

    private static boolean anyInReach(LocalPlayer player, List<Villager> members) {
        for (Villager m : members) {
            if (m.isAlive() && !m.isRemoved() && player.canInteractWithEntity(m, KEEP_REACH)) {
                return true;
            }
        }
        return false;
    }

    /** Who you speak to: the group member you're looking at, or the group's lead if you've looked away. */
    private static Villager spokenTo(Villager lead) {
        if (lookedAt != null && lookedAt.isAlive() && membersOf(lead).contains(lookedAt)) {
            return lookedAt;
        }
        return lead;
    }

    /** The middle of the group (or the villager), interpolated for smooth drawing. */
    static Vec3 centerOf(Villager lead, float partial, double heightFactor) {
        List<Villager> members = membersOf(lead);
        double x = 0;
        double y = 0;
        double z = 0;
        for (Villager m : members) {
            Vec3 p = m.getPosition(partial);
            x += p.x;
            y += p.y + m.getBbHeight() * heightFactor;
            z += p.z;
        }
        return new Vec3(x / members.size(), y / members.size(), z / members.size());
    }

    /** How far (blocks) the group's members spread out from its middle. */
    static double radiusOf(Villager lead) {
        Vec3 c = centerOf(lead, 1.0F, 0.0D);
        double r = 0.0D;
        for (Villager m : membersOf(lead)) {
            r = Math.max(r, Math.hypot(m.getX() - c.x, m.getZ() - c.z));
        }
        return r;
    }

    /** Whether the server's last mood update was about this villager or one standing with it. */
    static boolean moodIsFor(Villager v) {
        if (v.getId() == moodFor) {
            return true;
        }
        for (Villager m : membersOf(v)) {
            if (m.getId() == moodFor) {
                return true;
            }
        }
        return false;
    }

    private static float holdProgress() {
        return Math.min(1.0F, holdTicks / (float) holdTicksNeeded());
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
            double need = membersOf(v).size() > 1 ? FACE_COS_GROUP : FACE_COS;
            if (cos >= need && cos > bestCos && player.hasLineOfSight(v)) {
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
        if (!ProneConfig.get().lookPull || ProneConfig.get().reduceMotion || player == null || mc.level == null
                || !(inConversation(target) || mc.level.getGameTime() < engagedUntil)) {
            return;
        }
        Vec3 d = centerOf(target, 1.0F, 0.75D).subtract(player.getEyePosition());
        double flat = Math.sqrt(d.x * d.x + d.z * d.z);
        float wantYaw = (float) (Mth.atan2(d.z, d.x) * 180.0D / Math.PI) - 90.0F;
        float wantPitch = (float) -(Mth.atan2(d.y, flat) * 180.0D / Math.PI);
        float strength = ProneConfig.get().pullStrength / 100.0F;
        float dyaw = Mth.wrapDegrees(wantYaw - player.getYRot());
        float dpitch = wantPitch - player.getXRot();
        if (Math.abs(dyaw) > PULL_DEAD_ZONE) {
            player.setYRot(player.getYRot() + Mth.clamp(dyaw * PULL_YAW * strength, -PULL_MAX * strength, PULL_MAX * strength));
        }
        if (Math.abs(dpitch) > PULL_DEAD_ZONE) {
            player.setXRot(Mth.clamp(player.getXRot()
                    + Mth.clamp(dpitch * PULL_PITCH * strength, -PULL_MAX * strength, PULL_MAX * strength), -90.0F, 90.0F));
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

    static KeyMapping talkKey() {
        return talkKey;
    }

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
        return moodIsFor(v) && state == MoodPayload.TALKING;
    }

    /** Goodbye works mid-conversation and for a minute or two after you started one. */
    static boolean canSayGoodbye(Villager v) {
        return moodIsFor(v) && (state == MoodPayload.TALKING || state == MoodPayload.WINDOW);
    }

    /** To a group (not yet annoyed with you), the antagonize key is "Interrupt". */
    static boolean interrupting(Villager v) {
        return membersOf(v).size() > 1 && moodIsFor(v) && !"annoyed".equals(mood) && !"furious".equals(mood);
    }

    static boolean ignoringYou(Villager v) {
        return moodIsFor(v) && state == MoodPayload.IGNORING;
    }

    /** "Grumpy · Neutral" for this villager, "Not talking" if it's ignoring you, or null if not known yet. */
    static String moodOf(Villager v) {
        if (!moodIsFor(v) || mood == null) {
            return null;
        }
        if (state == MoodPayload.IGNORING) {
            return Component.translatable("talk.pronemod.ignoring").getString();
        }
        String m = Component.translatable("talk.pronemod.mood." + mood).getString();
        if (personality == null || personality.isEmpty()) {
            return m;
        }
        // "grumpy+wry+event": the personality, then tags (a dry wit, a villager in the middle of an event)
        String[] parts = personality.split("\\+");
        StringBuilder label = new StringBuilder(
                Component.translatable("talk.pronemod.personality." + parts[0]).getString());
        for (int i = 1; i < parts.length; i++) {
            label.append(" \u00b7 ").append(Component.translatable("talk.pronemod.tag." + parts[i]).getString());
        }
        return label + " \u00b7 " + m;
    }
}
