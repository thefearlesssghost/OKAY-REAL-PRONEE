package com.pronemod.client;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The floating "hold G" prompt: a little key button hovering beside the villager you could talk to, with a thin
 * ring around it that fills as you hold the key. It fades in and out and follows the villager on screen.
 */
public final class TalkPrompt {
    private static final int FACE = 0xFF8B8B8B;
    private static final int LIGHT = 0xFFDADADA;
    private static final int DARK = 0xFF4A4A4A;
    private static final int RING_BACK = 0x66FFFFFF;
    private static final int RING_FILL = 0xFFFFFFFF;
    private static final int RING_RADIUS = 11;
    private static final int RING_STEPS = 120;
    /** How far (blocks) to the player's right of the villager the prompt hovers, and the fade speed per tick. */
    private static final double SIDE = 0.55D;
    private static final float FADE_STEP = 0.2F;

    private static Villager shownOn;
    private static float fade;
    private static float prevFade;
    private static float progress;
    private static float prevProgress;

    private TalkPrompt() {
    }

    /** Every client tick: who the prompt is for (null = nobody) and how far the ring is filled (0 to 1). */
    static void tick(Villager target, float holdProgress) {
        prevFade = fade;
        prevProgress = progress;
        if (target != null) {
            shownOn = target;
            fade = Math.min(1.0F, fade + FADE_STEP);
        } else {
            fade = Math.max(0.0F, fade - FADE_STEP);
        }
        progress = holdProgress;
    }

    private static int alpha(int argb, float f) {
        int a = Math.round(((argb >>> 24) & 0xFF) * f);
        return (a << 24) | (argb & 0xFFFFFF);
    }

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        float partial = delta.getGameTimeDeltaPartialTick(false);
        float f = prevFade + (fade - prevFade) * partial;
        if (f <= 0.02F || shownOn == null || !shownOn.isAlive() || mc.options.hideGui || mc.screen != null
                || mc.player == null) {
            return;
        }
        // Where the villager's side is on screen: project a world point using the camera's own axes.
        Camera cam = mc.gameRenderer.getMainCamera();
        Vector3f left = cam.getLeftVector();
        Vector3f look = cam.getLookVector();
        Vector3f up = cam.getUpVector();
        Vec3 anchor = shownOn.getPosition(partial).add(0.0D, shownOn.getBbHeight() * 0.85D, 0.0D)
                .subtract(left.x() * SIDE, left.y() * SIDE, left.z() * SIDE);
        Vec3 rel = anchor.subtract(cam.getPosition());
        double depth = rel.x * look.x() + rel.y * look.y() + rel.z * look.z();
        if (depth < 0.3D) {
            return; // behind you
        }
        double across = rel.x * left.x() + rel.y * left.y() + rel.z * left.z();
        double high = rel.x * up.x() + rel.y * up.y() + rel.z * up.z();
        double scale = (g.guiHeight() / 2.0D) / Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0D);
        int sx = (int) Math.round(g.guiWidth() / 2.0D - across / depth * scale);
        int sy = (int) Math.round(g.guiHeight() / 2.0D - high / depth * scale);

        // The key button
        Component key = ProneModClient.talkKey().getTranslatedKeyMessage();
        int w = Math.max(13, mc.font.width(key) + 7);
        int h = 13;
        int x = sx - w / 2;
        int y = sy - h / 2;
        g.fill(x, y, x + w, y + h, alpha(FACE, f));
        g.fill(x, y, x + w, y + 1, alpha(LIGHT, f));
        g.fill(x, y, x + 1, y + h, alpha(LIGHT, f));
        g.fill(x, y + h - 1, x + w, y + h, alpha(DARK, f));
        g.fill(x + w - 1, y, x + w, y + h, alpha(DARK, f));
        if (f > 0.15F) {
            g.drawString(mc.font, key, sx - mc.font.width(key) / 2, y + 3, alpha(0xFFFFFFFF, f), true);
        }

        // The ring: faint all the way round, bright up to how long you've held (clockwise from the top)
        float p = prevProgress + (progress - prevProgress) * partial;
        int radius = RING_RADIUS + Math.max(0, (w - 13) / 2);
        for (int i = 0; i < RING_STEPS; i++) {
            double angle = -Math.PI / 2.0D + i * (2.0D * Math.PI / RING_STEPS);
            int px = sx + (int) Math.round(Math.cos(angle) * radius);
            int py = sy + (int) Math.round(Math.sin(angle) * radius);
            g.fill(px, py, px + 1, py + 1, alpha(i < p * RING_STEPS ? RING_FILL : RING_BACK, f));
        }
    }
}
