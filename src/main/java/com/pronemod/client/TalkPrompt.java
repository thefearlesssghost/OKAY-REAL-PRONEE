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
 * square ring around it that fills as you hold the key. It fades in and out and follows the villager on screen.
 */
public final class TalkPrompt {
    private static final int FACE = 0xFF8B8B8B;
    private static final int LIGHT = 0xFFDADADA;
    private static final int DARK = 0xFF4A4A4A;
    private static final int RING_BACK = 0x66FFFFFF;
    private static final int RING_FILL = 0xFFFFFFFF;
    /** Gap (pixels) between the key and the square ring around it. */
    private static final int RING_MARGIN = 3;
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
        // A group gets one prompt, hovering over the middle of it and clear of the villager on your right.
        int members = ProneModClient.membersOf(shownOn).size();
        double side = SIDE + (members > 1 ? ProneModClient.radiusOf(shownOn) : 0.0D);
        Vec3 anchor = ProneModClient.centerOf(shownOn, partial, members > 1 ? 1.0D : 0.85D)
                .subtract(left.x() * side, left.y() * side, left.z() * side);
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
        // Someone who can't talk right now: the whole prompt goes dim, and the ring stays empty.
        boolean blocked = ProneModClient.cantTalk(shownOn);
        if (blocked) {
            f *= 0.45F;
        }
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

        // The ring: a square just outside the key. Faint all the way round, bright up to how long you've held
        // (clockwise from the top middle).
        float p = prevProgress + (progress - prevProgress) * partial;
        int m = RING_MARGIN;
        int rx0 = x - m;
        int ry0 = y - m;
        int rx1 = x + w + m - 1;
        int ry1 = y + h + m - 1;
        int mid = (rx0 + rx1) / 2;
        java.util.List<int[]> path = ringPath(rx0, ry0, rx1, ry1, mid);
        int lit = blocked ? 0 : Math.round(p * path.size());
        for (int i = 0; i < path.size(); i++) {
            int[] dot = path.get(i);
            int dx = dot[0] + rx0;
            int dy = dot[1] + ry0;
            g.fill(dx, dy, dx + 1, dy + 1, alpha(i < lit ? RING_FILL : RING_BACK, f));
        }
        drawPips(g, members, mid, ry1, blocked, f);
    }

    /** The ring's pixels for a key of this size, worked out once per size (relative to the ring's corner). */
    private static int cachedW = -1;
    private static int cachedH = -1;
    private static java.util.List<int[]> cachedRing = java.util.List.of();

    private static java.util.List<int[]> ringPath(int rx0, int ry0, int rx1, int ry1, int mid) {
        int rw = rx1 - rx0;
        int rh = ry1 - ry0;
        if (rw != cachedW || rh != cachedH) {
            cachedRing = buildRing(0, 0, rw, rh, mid - rx0);
            cachedW = rw;
            cachedH = rh;
        }
        return cachedRing; // relative to the ring's top-left corner
    }

    private static java.util.List<int[]> buildRing(int rx0, int ry0, int rx1, int ry1, int mid) {
        java.util.List<int[]> path = new java.util.ArrayList<>();
        for (int px = mid; px <= rx1; px++) {
            path.add(new int[] {px, ry0});
        }
        for (int py = ry0 + 1; py <= ry1; py++) {
            path.add(new int[] {rx1, py});
        }
        for (int px = rx1 - 1; px >= rx0; px--) {
            path.add(new int[] {px, ry1});
        }
        for (int py = ry1 - 1; py >= ry0; py--) {
            path.add(new int[] {rx0, py});
        }
        for (int px = rx0 + 1; px < mid; px++) {
            path.add(new int[] {px, ry0});
        }
        return path;
    }

    private static void drawPips(GuiGraphics g, int members, int mid, int ry1, boolean blocked, float f) {
        // One small pip per villager under the ring: this is a group.
        if (members > 1) {
            int pip = 3;
            int gap = 2;
            int total = members * pip + (members - 1) * gap;
            int px = mid - total / 2;
            for (int i = 0; i < members; i++) {
                int ax = px + i * (pip + gap);
                g.fill(ax, ry1 + 4, ax + pip, ry1 + 4 + pip, alpha(blocked ? RING_BACK : RING_FILL, f));
            }
        }
    }
}
