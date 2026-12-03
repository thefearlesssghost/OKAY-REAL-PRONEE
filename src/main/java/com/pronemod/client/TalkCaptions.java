package com.pronemod.client;

import com.pronemod.LinePayload;
import com.pronemod.ProneConfig;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Villager talk as subtitles at the bottom of the screen, above the hotbar: "Name: what they said", newest at the
 * bottom, each staying up long enough to read and then fading. Overheard chatter is smaller-voiced (grey,
 * italic) and fainter the farther away it is. When the speaker is off to one side, a little arrow points to
 * them, like the game's own sound subtitles. Chat, subtitles or both is a setting.
 */
public final class TalkCaptions {
    private static final int MAX = 4;
    private static final int MAX_WIDTH = 280;

    private static final class Caption {
        final int entityId;
        final MutableComponent line;
        final boolean overheard;
        final boolean mine;
        final int life;
        int age;
        List<FormattedCharSequence> wrapped;
        int wrappedFor = -1;

        Caption(int entityId, MutableComponent line, boolean overheard, boolean mine, int life) {
            this.entityId = entityId;
            this.line = line;
            this.overheard = overheard;
            this.mine = mine;
            this.life = life;
        }
    }

    private static final List<Caption> shown = new ArrayList<>();

    private TalkCaptions() {
    }

    /** A line arrived from the server: show it where the settings say. */
    static void receive(Minecraft mc, LinePayload p) {
        ProneConfig cfg = ProneConfig.get();
        boolean overheard = (p.flags() & LinePayload.OVERHEARD) != 0;
        boolean mine = mc.player != null && p.entityId() == mc.player.getId();
        int mode = cfg.talkDisplay;
        boolean toChat = overheard ? (mode == 0 || cfg.overheardInChat) : mode != 1;
        boolean toCaption = mode != 0;
        if (toChat) {
            mc.gui.getChat().addMessage(Component.translatable("chat.type.text",
                    Component.literal(p.name()).withColor(p.color()), Component.literal(p.text())));
        }
        if (!toCaption) {
            return;
        }
        Component name = mine ? Component.translatable("talk.pronemod.you") : Component.literal(p.name());
        MutableComponent line;
        if (overheard) {
            line = Component.empty().append(name.copy().withColor(0x8FBF8F)).append(": ")
                    .append(Component.literal(p.text()).withStyle(ChatFormatting.ITALIC, ChatFormatting.GRAY));
        } else {
            int text = (p.flags() & LinePayload.CROSS) != 0 ? 0xFFE0C8C8
                    : (p.flags() & LinePayload.WARM) != 0 ? 0xFFE8F4E0 : 0xFFFFFFFF;
            line = Component.empty().append(name.copy().withColor(mine ? 0xFFFFFF : p.color())).append(": ")
                    .append(Component.literal(p.text()).withColor(text & 0xFFFFFF));
        }
        // long enough to read: about 2 seconds plus a bit per letter
        int life = Math.max(60, Math.min(220, 40 + p.text().length() * 2));
        shown.add(new Caption(p.entityId(), line, overheard, mine, life));
        while (shown.size() > MAX) {
            shown.remove(0);
        }
    }

    static void tick() {
        Iterator<Caption> it = shown.iterator();
        while (it.hasNext()) {
            Caption c = it.next();
            if (++c.age >= c.life) {
                it.remove();
            }
        }
    }

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (shown.isEmpty() || mc.options.hideGui || mc.player == null || mc.level == null) {
            return;
        }
        Font font = mc.font;
        float scale = ProneConfig.get().subtitleScale / 100.0F;
        int w = (int) (g.guiWidth() / scale);
        int h = (int) (g.guiHeight() / scale);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1.0F);
        float partial = delta.getGameTimeDeltaPartialTick(false);
        int bottom = h - 74;
        int y = bottom;
        Camera cam = mc.gameRenderer.getMainCamera();
        for (int i = shown.size() - 1; i >= 0; i--) {
            Caption c = shown.get(i);
            if (c.wrappedFor != w) {
                c.wrapped = font.split(c.line, Math.min(MAX_WIDTH, w - 40));
                c.wrappedFor = w;
            }
            float age = c.age + partial;
            float alpha = Math.min(1.0F, Math.min(age / 3.0F, (c.life - age) / 12.0F));
            Entity speaker = mc.level.getEntity(c.entityId);
            if (c.overheard && speaker != null) {
                double d = speaker.distanceTo(mc.player);
                alpha *= (float) Math.max(0.45D, Math.min(1.0D, 1.15D - d / 18.0D));
            }
            if (alpha <= 0.03F) {
                y -= c.wrapped.size() * 10 + 4;
                continue;
            }
            int lineW = 0;
            for (FormattedCharSequence s : c.wrapped) {
                lineW = Math.max(lineW, font.width(s));
            }
            int blockH = c.wrapped.size() * 10;
            int top = y - blockH;
            int x = w / 2 - lineW / 2;
            int bg = Math.round(alpha * (c.overheard ? 0x60 : 0x90)) << 24;
            g.fill(x - 4, top - 2, x + lineW + 4, y + 1, bg);
            int a = Math.max(5, Math.round(alpha * 255)) << 24;
            for (int k = 0; k < c.wrapped.size(); k++) {
                g.drawString(font, c.wrapped.get(k), x, top + k * 10, a | 0xFFFFFF, true);
            }
            // where the speaker is, if they're off to the side (not for your own lines)
            if (speaker != null && !c.mine) {
                Vector3f look = cam.getLookVector();
                Vector3f left = cam.getLeftVector();
                Vec3 to = speaker.getEyePosition(partial).subtract(cam.getPosition());
                double ahead = to.x * look.x() + to.y * look.y() + to.z * look.z();
                double side = to.x * left.x() + to.y * left.y() + to.z * left.z();
                double angle = Math.toDegrees(Math.atan2(side, ahead));
                if (Math.abs(angle) > 35.0D) {
                    String arrow = angle > 0 ? "<" : ">";
                    int ax = angle > 0 ? x - 4 - font.width(arrow) - 3 : x + lineW + 7;
                    g.drawString(font, arrow, ax, top + (blockH - 9) / 2, a | 0xFFFFFF, true);
                }
            }
            y = top - 4;
        }
        g.pose().popPose();
    }

    static void clear() {
        shown.clear();
    }
}
