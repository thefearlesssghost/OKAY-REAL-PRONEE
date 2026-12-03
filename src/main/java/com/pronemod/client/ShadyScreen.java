package com.pronemod.client;

import com.pronemod.ShadyActPayload;
import com.pronemod.ShadyOpenPayload;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/**
 * The Shady Villager's deal screen: the same dark stone plate as the talk popup. One row per offer (what's on
 * the box, the price, Buy and Haggle), and whatever he last said at the bottom. Click a row to hear his pitch.
 */
public class ShadyScreen extends Screen {
    private static final int EDGE = 0xF01B1B1B;
    private static final int STONE = 0xFF585858;
    private static final int PLATE = 0xEB161616;
    private static final int ROW = 0xFF202020;
    private static final int ROW_HOVER = 0xFF2C2C2C;
    private static final int NAME = 0xFFFFFFFF;
    private static final int DIM = 0xFFA8A8A8;
    private static final int SPEECH = 0xFF8FD18F;
    private static final int BROKE = 0xFFE05A5A;

    private static final int W = 300;
    private static final int ROW_H = 24;
    private static final int PAD = 10;

    private ShadyOpenPayload data;
    private int left;
    private int top;
    private int plateH;

    public ShadyScreen(ShadyOpenPayload data) {
        super(Component.translatable("shady.pronemod.title"));
        this.data = data;
    }

    public int entityId() {
        return data.entityId();
    }

    public void update(ShadyOpenPayload next) {
        this.data = next;
        this.rebuildWidgets();
    }

    @Override
    protected void init() {
        int rows = data.offers().size();
        plateH = PAD + 12 + 12 + 4 + rows * ROW_H + 8 + 36 + PAD;
        left = (this.width - W) / 2;
        top = (this.height - plateH) / 2;
        for (int i = 0; i < rows; i++) {
            final int index = i;
            ShadyOpenPayload.Entry e = data.offers().get(i);
            int y = rowTop(i);
            boolean afford = canAfford(e.price());
            boolean open = e.stock() > 0;
            Button buy = Button.builder(Component.translatable("shady.pronemod.buy"),
                    b -> send(index, ShadyActPayload.BUY)).bounds(left + W - 94, y + 3, 40, 18).build();
            buy.active = open && afford;
            this.addRenderableWidget(buy);
            Button haggle = Button.builder(Component.translatable("shady.pronemod.haggle"),
                    b -> send(index, ShadyActPayload.HAGGLE)).bounds(left + W - 50, y + 3, 44, 18).build();
            haggle.active = open && e.haggle() == 0;
            this.addRenderableWidget(haggle);
        }
    }

    private int rowTop(int i) {
        return top + PAD + 12 + 12 + 4 + i * ROW_H;
    }

    private boolean canAfford(ItemStack price) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        int have = 0;
        for (ItemStack s : mc.player.getInventory().items) {
            if (ItemStack.isSameItem(s, price)) {
                have += s.getCount();
            }
        }
        for (ItemStack s : mc.player.getInventory().offhand) {
            if (ItemStack.isSameItem(s, price)) {
                have += s.getCount();
            }
        }
        return have >= price.getCount();
    }

    private void send(int index, int kind) {
        ClientPlayNetworking.send(new ShadyActPayload(data.entityId(), index, kind));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }
        for (int i = 0; i < data.offers().size(); i++) {
            int y = rowTop(i);
            if (mx >= left + 6 && mx < left + W - 100 && my >= y && my < y + ROW_H - 2) {
                send(i, ShadyActPayload.ASK);
                return true;
            }
        }
        return false;
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        Entity dealer = mc.level == null ? null : mc.level.getEntity(data.entityId());
        if (dealer == null || !dealer.isAlive() || mc.player == null || mc.player.distanceToSqr(dealer) > 100.0D) {
            this.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * The background: a plain dim (no blur) and the plate with its row panels. Screen.render draws this first,
     * then the buttons; the item icons, text and tooltip go on top of everything in render(). (Vanilla's
     * renderBackground blurs everything drawn before it, which is what made this screen look blurry.)
     */
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        this.renderTransparentBackground(g);
        chamfer(g, left, top, left + W, top + plateH, 3, EDGE);
        chamfer(g, left + 1, top + 1, left + W - 1, top + plateH - 1, 2, STONE);
        chamfer(g, left + 2, top + 2, left + W - 2, top + plateH - 2, 2, PLATE);
        for (int i = 0; i < data.offers().size(); i++) {
            int y = rowTop(i);
            boolean over = mx >= left + 6 && mx < left + W - 6 && my >= y && my < y + ROW_H - 2;
            g.fill(left + 6, y, left + W - 6, y + ROW_H - 2, over ? ROW_HOVER : ROW);
        }
        int sy = top + plateH - PAD - 36;
        g.fill(left + 6, sy - 2, left + W - 6, sy + 36 - 2, 0xFF101010);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);

        g.drawString(font, this.title, left + PAD, top + PAD, NAME, true);
        Component level = Component.translatable("shady.pronemod.type." + data.dealer()).append(" \u00b7 ")
                .append(Component.translatable("shady.pronemod.level." + data.shadiness()));
        g.drawString(font, level, left + W - PAD - font.width(level), top + PAD, DIM, true);
        g.drawString(font, Component.translatable("shady.pronemod.hint"), left + PAD, top + PAD + 12, DIM, false);

        List<ShadyOpenPayload.Entry> offers = data.offers();
        ItemStack hovered = ItemStack.EMPTY;
        for (int i = 0; i < offers.size(); i++) {
            ShadyOpenPayload.Entry e = offers.get(i);
            int y = rowTop(i);
            boolean gone = e.stock() <= 0;
            g.renderItem(e.item(), left + 10, y + 3);
            g.renderItemDecorations(font, e.item(), left + 10, y + 3);
            Component name = gone ? Component.translatable("shady.pronemod.soldout") : e.item().getHoverName();
            String shown = font.plainSubstrByWidth(name.getString(), 104);
            g.drawString(font, shown, left + 32, y + 8, gone ? DIM : NAME, true);
            int px = left + W - 150;
            g.renderItem(e.price(), px, y + 3);
            g.drawString(font, "x" + e.price().getCount(), px + 18, y + 8, canAfford(e.price()) ? NAME : BROKE, true);
            if (mx >= left + 10 && mx < left + 26 && my >= y + 3 && my < y + 19) {
                hovered = e.item();
            } else if (mx >= px && mx < px + 16 && my >= y + 3 && my < y + 19) {
                hovered = e.price();
            }
        }
        int sy = top + plateH - PAD - 36;
        List<FormattedCharSequence> lines = font.split(FormattedText.of(data.line()), W - 2 * PAD - 4);
        for (int i = 0; i < Math.min(3, lines.size()); i++) {
            g.drawString(font, lines.get(i), left + PAD + 2, sy + 2 + i * 10, SPEECH, false);
        }
        if (!hovered.isEmpty()) {
            g.renderTooltip(font, hovered.getHoverName(), mx, my);
        }
    }

    /** A filled box with its four corners cut off (a stone plate). */
    private static void chamfer(GuiGraphics g, int x0, int y0, int x1, int y1, int cut, int color) {
        for (int i = 0; i < cut; i++) {
            int inset = cut - i;
            g.fill(x0 + inset, y0 + i, x1 - inset, y0 + i + 1, color);
            g.fill(x0 + inset, y1 - i - 1, x1 - inset, y1 - i, color);
        }
        g.fill(x0, y0 + cut, x1, y1 - cut, color);
    }
}
