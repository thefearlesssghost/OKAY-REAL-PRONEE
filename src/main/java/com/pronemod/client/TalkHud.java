package com.pronemod.client;

import com.pronemod.TalkPayload;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.npc.Villager;

/**
 * The talk popup: a dark stone plate in the bottom-right corner, shown while its menu is open (hold the Talk key facing a villager)
 * within reach. Villager's name, how it feels about you, and the Greet / Antagonize keys. It eases in slowly and
 * hangs around a moment after you look away, so it never flickers.
 */
public final class TalkHud {
    // Colors (ARGB), matching the mockup
    private static final int EDGE = 0xF01B1B1B;
    private static final int STONE = 0xFF585858;
    private static final int PLATE = 0xEB161616;
    private static final int DIVIDER = 0xFF3A3A3A;
    private static final int NAME = 0xFFFFFFFF;
    private static final int MOOD = 0xFFA8A8A8;
    private static final int LABEL = 0xFFE0E0E0;
    private static final int LABEL_COOLDOWN = 0xFF8A8A8A;
    private static final int KEY_FACE = 0xFF8B8B8B;
    private static final int KEY_FACE_PRESSED = 0xFF6F6F6F;
    private static final int KEY_LIGHT = 0xFFDADADA;
    private static final int KEY_DARK = 0xFF4A4A4A;

    private static final int MARGIN = 6;
    /** Ticks to slide fully in, and to slide back out. */
    private static final int SLIDE_IN_TICKS = 12;
    private static final int SLIDE_OUT_TICKS = 14;
    /** Ticks it stays fully shown after you stop facing the villager. */
    private static final int LINGER_TICKS = 24;

    /** 0 = hidden, 1 = fully in. Eased when drawn. */
    private static float shown;
    private static float prevShown;
    private static int linger;
    private static Villager lastTarget;

    private TalkHud() {
    }

    /** Called every client tick with the villager whose menu is open (or null). */
    static void tick(Villager target) {
        prevShown = shown;
        if (target != null) {
            lastTarget = target;
            linger = LINGER_TICKS;
            shown = Math.min(1F, shown + 1F / SLIDE_IN_TICKS);
        } else if (linger > 0) {
            linger--;
        } else {
            shown = Math.max(0F, shown - 1F / SLIDE_OUT_TICKS);
        }
        if (com.pronemod.ProneConfig.get().reduceMotion) {
            // no sliding: it's simply there, or not
            shown = (target != null || linger > 0) ? 1F : 0F;
            prevShown = shown;
        }
    }

    private static float ease(float t) {
        return t * t * (3F - 2F * t);
    }

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if ((shown <= 0F && prevShown <= 0F) || lastTarget == null || mc.options.hideGui || mc.screen != null || mc.player == null) {
            return;
        }
        Font font = mc.font;
        long now = mc.level == null ? 0 : mc.level.getGameTime();
        boolean cooling = ProneModClient.onCooldown(now);

        java.util.List<Villager> members = ProneModClient.membersOf(lastTarget);
        boolean group = members.size() > 1;
        Component name = group ? Component.translatable("talk.pronemod.group." + members.size())
                : lastTarget.getDisplayName();
        String who = null;
        if (group) {
            // who's in it: "Farmer, Librarian, Cleric", shortened to fit
            StringBuilder sb = new StringBuilder();
            for (Villager m : members) {
                sb.append(sb.length() == 0 ? "" : ", ").append(m.getDisplayName().getString());
            }
            who = font.plainSubstrByWidth(sb.toString(), 150);
            if (who.length() < sb.length()) {
                who = who.substring(0, Math.max(0, who.length() - 1)) + "\u2026";
            }
        }
        String moodText = ProneModClient.moodOf(lastTarget);
        Component greet = Component.translatable("talk.pronemod.greet");
        Component antagonize = Component.translatable(
                ProneModClient.interrupting(lastTarget) ? "talk.pronemod.interrupt" : "talk.pronemod.antagonize");
        Component bye = Component.translatable("talk.pronemod.goodbye");
        Component greetKey = ProneModClient.greetKey().getTranslatedKeyMessage();
        Component antagonizeKey = ProneModClient.antagonizeKey().getTranslatedKeyMessage();
        Component byeKey = ProneModClient.goodbyeKey().getTranslatedKeyMessage();
        boolean talking = ProneModClient.canSayGoodbye(lastTarget);
        boolean ignored = ProneModClient.ignoringYou(lastTarget);

        int keyW = Math.max(keyWidth(font, greetKey), keyWidth(font, antagonizeKey));
        if (talking) {
            keyW = Math.max(keyW, keyWidth(font, byeKey));
        }
        int header = Math.max(font.width(name) + (moodText == null ? 0 : 12 + font.width(moodText)),
                who == null ? 0 : font.width(who));
        int rows = keyW + 6 + Math.max(font.width(greet), Math.max(font.width(antagonize), font.width(bye)));
        int innerW = Math.max(header, rows) + 12;
        int innerH = 6 + 9 + 4 + 2 + 4 + 12 + 2 + 12 + 5 + (talking ? 14 : 0) + (who == null ? 0 : 11);
        int w = innerW + 4;
        int h = innerH + 4;

        // Slide in from the right
        float partial = delta.getGameTimeDeltaPartialTick(false);
        float t = ease(Math.max(0F, Math.min(1F, prevShown + (shown - prevShown) * partial)));
        int slide = Math.round((1F - t) * (w + MARGIN));
        int x = g.guiWidth() - w - MARGIN + slide;
        int y = g.guiHeight() - h - MARGIN;

        // The plate: dark edge, stone border, dark face, all with cut corners
        chamfer(g, x, y, x + w, y + h, 3, EDGE);
        chamfer(g, x + 1, y + 1, x + w - 1, y + h - 1, 2, STONE);
        chamfer(g, x + 2, y + 2, x + w - 2, y + h - 2, 2, PLATE);

        int cx = x + 2 + 6;
        int cy = y + 2 + 6;
        g.drawString(font, name, cx, cy, NAME, true);
        if (moodText != null) {
            g.drawString(font, moodText, x + w - 2 - 6 - font.width(moodText), cy, MOOD, true);
        }
        cy += 9 + 4;
        if (who != null) {
            g.drawString(font, who, cx, cy - 2, MOOD, false);
            cy += 11;
        }
        g.fill(cx - 2, cy, x + w - 2 - 4, cy + 2, DIVIDER);
        cy += 2 + 4;

        long pressedAt = ProneModClient.lastPressTick();
        boolean flash = now - pressedAt < 4;
        int action = ProneModClient.lastPressAction();
        boolean dim = cooling || ignored;
        row(g, font, cx, cy, keyW, greetKey, greet, dim, flash && action == TalkPayload.GREET);
        cy += 12 + 2;
        row(g, font, cx, cy, keyW, antagonizeKey, antagonize, dim, flash && action == TalkPayload.ANTAGONIZE);
        if (talking) {
            cy += 12 + 2;
            row(g, font, cx, cy, keyW, byeKey, bye, cooling, flash && action == TalkPayload.GOODBYE);
        }
    }

    private static int keyWidth(Font font, Component key) {
        return Math.max(12, font.width(key) + 6);
    }

    /** One option: a little stone key button, then its label. */
    private static void row(GuiGraphics g, Font font, int x, int y, int keyW, Component key, Component label,
                            boolean cooling, boolean pressed) {
        int kh = 12;
        g.fill(x, y, x + keyW, y + kh, pressed ? KEY_FACE_PRESSED : KEY_FACE);
        int light = pressed ? KEY_DARK : KEY_LIGHT;
        int dark = pressed ? KEY_LIGHT : KEY_DARK;
        g.fill(x, y, x + keyW, y + 1, light);
        g.fill(x, y, x + 1, y + kh, light);
        g.fill(x, y + kh - 1, x + keyW, y + kh, dark);
        g.fill(x + keyW - 1, y, x + keyW, y + kh, dark);
        int kx = x + (keyW - font.width(key)) / 2 + (pressed ? 1 : 0);
        g.drawString(font, key, kx, y + 2 + (pressed ? 1 : 0), 0xFFFFFFFF, true);
        g.drawString(font, label, x + keyW + 6, y + 2, cooling ? LABEL_COOLDOWN : LABEL, true);
    }

    /** A filled rectangle with its corners cut off in pixel steps, like Minecraft's own panels. */
    private static void chamfer(GuiGraphics g, int x1, int y1, int x2, int y2, int cut, int color) {
        for (int i = 0; i < cut; i++) {
            int inset = cut - i;
            g.fill(x1 + inset, y1 + i, x2 - inset, y1 + i + 1, color);
            g.fill(x1 + inset, y2 - i - 1, x2 - inset, y2 - i, color);
        }
        g.fill(x1, y1 + cut, x2, y2 - cut, color);
    }
}
