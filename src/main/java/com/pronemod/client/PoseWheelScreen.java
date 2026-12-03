package com.pronemod.client;

import com.pronemod.EntitySeat;
import com.pronemod.Pose;
import com.pronemod.PoseState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import java.io.IOException;

/**
 * The pose wheel. Hold the key, point at a pose, let go. A quick tap keeps it open so you can click instead.
 *
 * Drawn pixel by pixel on the GUI's own pixel grid, so it scales with GUI Scale exactly like vanilla menus.
 * Each slice is styled as a vanilla button: black edge, light top-left bevel, dark bottom-right bevel,
 * stone-grey face that turns blue on hover, 0xE0E0E0 text that turns yellow on hover, and the button click.
 * Your own player (skin, armor and all) previews each pose.
 */
public class PoseWheelScreen extends GuiScreen {
    /** Clockwise from the top. Number keys 1-4 pick them in this order too. */
    private static final Pose[] OPTIONS = {Pose.SITTING, Pose.PRONE, Pose.LYING, Pose.WAVING};
    /** Which way each preview faces, chosen so the pose reads clearly. */
    private static final float[] VIEW_YAW = {25.0F, -70.0F, 70.0F, 20.0F};
    private static final int CENTER = -1;
    private static final long TAP_MS = 250L;

    // Colours from vanilla's button texture (gui/widgets.png)
    private static final int EDGE = 0xFF000000;
    private static final int EDGE_CURRENT = 0xFFFFFFFF;
    private static final int FACE = 0xFF6F6F6F;
    private static final int FACE_LIGHT = 0xFFAAAAAA;
    private static final int FACE_DARK = 0xFF565656;
    private static final int HOVER = 0xFF7E88BF;
    private static final int HOVER_LIGHT = 0xFFA8B3E8;
    private static final int HOVER_DARK = 0xFF59629A;
    private static final int TEXT = 0xE0E0E0;
    private static final int TEXT_HOVER = 0xFFFFA0;
    private static final int TEXT_HINT = 0xA0A0A0;

    /** Pixel regions: slices 0-3, the middle button, or nothing. */
    private static final int REGION_NONE = -1;
    private static final int REGION_CENTER = 4;
    /** Half the gap between neighbouring slices, in GUI pixels. */
    private static final double SLICE_GAP = 1.0D;

    /** The wheel as horizontal runs of same-coloured pixels: x, y, length, colour (relative to the centre). */
    private int[] runs = new int[0];
    private int runCount;
    private String runsKey = "";

    private final long openedAt = Minecraft.getSystemTime();
    /** Opened with a quick tap: stays open until you click or press the key again. */
    private boolean sticky;
    private boolean done;
    private int hovered = CENTER;

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (done || mc.thePlayer == null) {
            return;
        }
        int cx = width / 2;
        int cy = height / 2;
        Pose current = PoseState.poseOf(mc.thePlayer);
        boolean seated = mc.thePlayer.ridingEntity instanceof EntitySeat;
        String middle = I18n.format(current != Pose.STANDING || seated ? "pose.pronemod.standing" : "pose.pronemod.cancel");
        // In GUI pixels, so it scales with GUI Scale like vanilla menus. Leave room for the hint underneath and
        // keep inside narrow windows; the middle button is always wide enough for its label.
        int outer = Math.max(32, Math.min(96, Math.min(height / 2 - 20, width / 2 - 4)));
        int inner = Math.min(outer * 11 / 20, Math.max(outer * 3 / 10, fontRendererObj.getStringWidth(middle) / 2 + 4));
        hovered = pick(mouseX - cx, mouseY - cy, inner);

        if (!sticky && !ClientEvents.isWheelKeyDown()) {
            if (hovered == CENTER && Minecraft.getSystemTime() - openedAt < TAP_MS) {
                sticky = true;
            } else {
                choose(hovered);
                return;
            }
        }

        // The wheel, rebuilt only when its size, the hovered slice or your pose changes
        int currentRegion = REGION_NONE;
        for (int i = 0; i < OPTIONS.length; i++) {
            if (OPTIONS[i] == current) {
                currentRegion = i;
            }
        }
        int hoveredRegion = hovered == CENTER ? REGION_CENTER : hovered;
        String key = outer + "/" + inner + "/" + hoveredRegion + "/" + currentRegion;
        if (!key.equals(runsKey)) {
            buildWheel(outer, inner, hoveredRegion, currentRegion);
            runsKey = key;
        }
        drawWheel(cx, cy);

        // Your player in each pose, with its name underneath
        int mid = (inner + outer) / 2 + 2;
        int scale = Math.max(8, outer / 5);
        int[] labelX = new int[OPTIONS.length];
        int[] labelY = new int[OPTIONS.length];
        for (int i = 0; i < OPTIONS.length; i++) {
            Pose pose = OPTIONS[i];
            double a = Math.toRadians(i * 90);
            int sx = cx + (int) Math.round(Math.sin(a) * mid);
            int sy = cy - (int) Math.round(Math.cos(a) * mid);
            float feet = pose == Pose.WAVING ? 0.95F : pose == Pose.SITTING ? 0.55F : 0.2F;
            int feetY = sy + Math.round(feet * scale) - 2;
            drawPreview(sx, feetY, scale, pose, VIEW_YAW[i]);
            labelX[i] = sx;
            labelY[i] = feetY + 3;
        }

        // Text goes in front of the 3D previews
        GlStateManager.pushMatrix();
        GlStateManager.translate(0.0F, 0.0F, 200.0F);
        for (int i = 0; i < OPTIONS.length; i++) {
            drawCenteredString(fontRendererObj, I18n.format(OPTIONS[i].translationKey()), labelX[i], labelY[i],
                    i == hovered ? TEXT_HOVER : TEXT);
        }

        drawCenteredString(fontRendererObj, middle, cx, cy - fontRendererObj.FONT_HEIGHT / 2,
                hovered == CENTER ? TEXT_HOVER : TEXT);

        String hint = sticky
                ? I18n.format("pose.pronemod.hint.click")
                : I18n.format("pose.pronemod.hint.release", GameSettings.getKeyDisplayString(ClientEvents.wheelKey.getKeyCode()));
        drawCenteredString(fontRendererObj, hint, cx, cy + outer + 6, TEXT_HINT);
        GlStateManager.popMatrix();

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton == 0) {
            choose(hovered);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == ClientEvents.wheelKey.getKeyCode()) {
            choose(hovered);
            return;
        }
        if (keyCode >= Keyboard.KEY_1 && keyCode < Keyboard.KEY_1 + OPTIONS.length) {
            choose(keyCode - Keyboard.KEY_1);
            return;
        }
        super.keyTyped(typedChar, keyCode); // Esc closes without changing anything
    }

    private void choose(int index) {
        if (done) {
            return;
        }
        done = true;
        mc.displayGuiScreen(null);
        Pose pose = index == CENTER ? null : OPTIONS[index];
        if (pose != null || PoseState.poseOf(mc.thePlayer) != Pose.STANDING
                || mc.thePlayer.ridingEntity instanceof EntitySeat) {
            mc.getSoundHandler().playSound(PositionedSoundRecord.create(new ResourceLocation("gui.button.press"), 1.0F));
        }
        ClientEvents.choose(pose);
    }

    /** Which slice the mouse points at: the middle, or the slice in that direction however far out. */
    private static int pick(int dx, int dy, int inner) {
        if (dx * dx + dy * dy < inner * inner) {
            return CENTER;
        }
        return slice(dx, dy);
    }

    /** Slice in a direction from the centre: 0 = top, then clockwise. */
    private static int slice(double dx, double dy) {
        double degrees = Math.toDegrees(Math.atan2(dx, -dy));
        double wrapped = ((degrees + 45.0D) % 360.0D + 360.0D) % 360.0D;
        return Math.min(OPTIONS.length - 1, (int) (wrapped / 90.0D));
    }

    // ---- drawing helpers ----------------------------------------------------------------------

    /** Which region the GUI pixel at (px, py) from the centre belongs to (tested at the pixel's middle). */
    private static int region(int px, int py, int inner, int ringInner, int outer) {
        double dx = px + 0.5D;
        double dy = py + 0.5D;
        double d2 = dx * dx + dy * dy;
        if (d2 < inner * inner) {
            return REGION_CENTER;
        }
        if (d2 < ringInner * ringInner || d2 >= outer * outer) {
            return REGION_NONE;
        }
        // A 2px gap along the diagonals so each slice is its own button
        if (Math.min(Math.abs(dx - dy), Math.abs(dx + dy)) < SLICE_GAP * Math.sqrt(2.0D)) {
            return REGION_NONE;
        }
        return slice(dx, dy);
    }

    /**
     * Colours every GUI pixel of the wheel like a vanilla button: the outermost pixel of each slice is the
     * black edge (white for the pose you're in), the next one in is light on the top/left and dark on the
     * bottom/right, and the rest is the face.
     */
    private void buildWheel(int outer, int inner, int hoveredRegion, int currentRegion) {
        int ringInner = inner + 2; // a 2px gap between the middle button and the ring
        int size = outer * 2 + 2;  // one spare pixel all round so neighbours are always in range
        int[][] reg = new int[size][size];
        for (int gy = 0; gy < size; gy++) {
            for (int gx = 0; gx < size; gx++) {
                reg[gy][gx] = region(gx - 1 - outer, gy - 1 - outer, inner, ringInner, outer);
            }
        }

        runCount = 0;
        for (int gy = 1; gy < size - 1; gy++) {
            int runStart = 0;
            int runColor = 0;
            boolean inRun = false;
            for (int gx = 1; gx < size; gx++) {
                int color = 0;
                boolean filled = false;
                int r = gx < size - 1 ? reg[gy][gx] : REGION_NONE;
                if (r != REGION_NONE) {
                    filled = true;
                    boolean hover = r == hoveredRegion;
                    if (isEdge(reg, gx, gy)) {
                        color = r == currentRegion ? EDGE_CURRENT : EDGE;
                    } else if (isEdgeOf(reg, gx - 1, gy, r) || isEdgeOf(reg, gx, gy - 1, r)) {
                        color = hover ? HOVER_LIGHT : FACE_LIGHT;
                    } else if (isEdgeOf(reg, gx + 1, gy, r) || isEdgeOf(reg, gx, gy + 1, r)) {
                        color = hover ? HOVER_DARK : FACE_DARK;
                    } else {
                        color = hover ? HOVER : FACE;
                    }
                }
                if (inRun && (!filled || color != runColor)) {
                    addRun(runStart - 1 - outer, gy - 1 - outer, gx - runStart, runColor);
                    inRun = false;
                }
                if (filled && !inRun) {
                    runStart = gx;
                    runColor = color;
                    inRun = true;
                }
            }
        }
    }

    private static boolean isEdge(int[][] reg, int gx, int gy) {
        int r = reg[gy][gx];
        return r != REGION_NONE
                && (reg[gy][gx - 1] != r || reg[gy][gx + 1] != r || reg[gy - 1][gx] != r || reg[gy + 1][gx] != r);
    }

    private static boolean isEdgeOf(int[][] reg, int gx, int gy, int region) {
        return reg[gy][gx] == region && isEdge(reg, gx, gy);
    }

    private void addRun(int x, int y, int length, int color) {
        if (runCount * 4 + 4 > runs.length) {
            int[] bigger = new int[Math.max(256, runs.length * 2)];
            System.arraycopy(runs, 0, bigger, 0, runCount * 4);
            runs = bigger;
        }
        runs[runCount * 4] = x;
        runs[runCount * 4 + 1] = y;
        runs[runCount * 4 + 2] = length;
        runs[runCount * 4 + 3] = color;
        runCount++;
    }

    /** All the runs in one batch, each a 1-pixel-tall rectangle on the GUI grid. */
    private void drawWheel(int cx, int cy) {
        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < runCount; i++) {
            int x0 = cx + runs[i * 4];
            int y0 = cy + runs[i * 4 + 1];
            int x1 = x0 + runs[i * 4 + 2];
            int y1 = y0 + 1;
            int color = runs[i * 4 + 3];
            vertex(wr, x0, y1, color);
            vertex(wr, x1, y1, color);
            vertex(wr, x1, y0, color);
            vertex(wr, x0, y0, color);
        }
        tessellator.draw();
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void vertex(WorldRenderer wr, double x, double y, int argb) {
        wr.pos(x, y, 0.0D)
                .color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24)
                .endVertex();
    }

    /** Like the inventory screen's player preview, but in a chosen pose and from a chosen angle. */
    private void drawPreview(int x, int y, int scale, Pose pose, float viewYaw) {
        EntityPlayerSP player = mc.thePlayer;
        float bodyYaw = player.renderYawOffset;
        float prevBodyYaw = player.prevRenderYawOffset;
        float yaw = player.rotationYaw;
        float prevYaw = player.prevRotationYaw;
        float pitch = player.rotationPitch;
        float prevPitch = player.prevRotationPitch;
        float headYaw = player.rotationYawHead;
        float prevHeadYaw = player.prevRotationYawHead;
        float swing = player.limbSwingAmount;
        float prevSwing = player.prevLimbSwingAmount;

        GlStateManager.enableColorMaterial();
        GlStateManager.enableDepth();
        GlStateManager.pushMatrix();
        GlStateManager.translate((float) x, (float) y, 50.0F);
        GlStateManager.scale((float) -scale, (float) scale, (float) scale);
        GlStateManager.rotate(180.0F, 0.0F, 0.0F, 1.0F);
        GlStateManager.rotate(135.0F, 0.0F, 1.0F, 0.0F);
        RenderHelper.enableStandardItemLighting();
        GlStateManager.rotate(-135.0F, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(18.0F, 1.0F, 0.0F, 0.0F); // look down on it a little

        player.renderYawOffset = viewYaw;
        player.prevRenderYawOffset = viewYaw;
        player.rotationYaw = viewYaw;
        player.prevRotationYaw = viewYaw;
        player.rotationYawHead = viewYaw;
        player.prevRotationYawHead = viewYaw;
        player.rotationPitch = 0.0F;
        player.prevRotationPitch = 0.0F;
        player.limbSwingAmount = 0.0F;
        player.prevLimbSwingAmount = 0.0F;

        RenderManager renderManager = mc.getRenderManager();
        renderManager.setPlayerViewY(180.0F);
        renderManager.setRenderShadow(false);
        PoseRenderer.previewPose = pose;
        try {
            renderManager.renderEntityWithPosYaw(player, 0.0D, 0.0D, 0.0D, 0.0F, 1.0F);
        } finally {
            PoseRenderer.previewPose = null;
            renderManager.setRenderShadow(true);
            player.renderYawOffset = bodyYaw;
            player.prevRenderYawOffset = prevBodyYaw;
            player.rotationYaw = yaw;
            player.prevRotationYaw = prevYaw;
            player.rotationPitch = pitch;
            player.prevRotationPitch = prevPitch;
            player.rotationYawHead = headYaw;
            player.prevRotationYawHead = prevHeadYaw;
            player.limbSwingAmount = swing;
            player.prevLimbSwingAmount = prevSwing;

            GlStateManager.popMatrix();
            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableRescaleNormal();
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GlStateManager.disableTexture2D();
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        }
    }
}
