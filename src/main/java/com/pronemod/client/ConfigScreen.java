package com.pronemod.client;

import com.pronemod.ProneConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Prone's settings: toggles and sliders in two columns, saved when you press Done. */
public class ConfigScreen extends Screen {
    private final Screen parent;
    private final ProneConfig cfg = ProneConfig.get();
    private final List<Runnable> adders = new ArrayList<>();

    public ConfigScreen(Screen parent) {
        super(Component.translatable("config.pronemod.title"));
        this.parent = parent;
    }

    private void toggle(String id, BooleanSupplier get, Consumer<Boolean> set) {
        adders.add(() -> {
            int i = rowIndex++;
            Button b = Button.builder(label(id, get.getAsBoolean() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF),
                    button -> {
                        set.accept(!get.getAsBoolean());
                        button.setMessage(label(id, get.getAsBoolean() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF));
                    }).bounds(colX(i), rowY(i), 150, 20).build();
            addRenderableWidget(b);
        });
    }

    private void slider(String id, int min, int max, String unit, IntSupplier get, IntConsumer set) {
        adders.add(() -> {
            int i = rowIndex++;
            addRenderableWidget(new AbstractSliderButton(colX(i), rowY(i), 150, 20, Component.empty(),
                    (get.getAsInt() - min) / (double) (max - min)) {
                {
                    updateMessage();
                }

                private int current() {
                    return min + (int) Math.round(value * (max - min));
                }

                @Override
                protected void updateMessage() {
                    setMessage(label(id, Component.literal(current() + unit)));
                }

                @Override
                protected void applyValue() {
                    set.accept(current());
                }
            });
        });
    }

    private static Component label(String id, Component value) {
        return Component.translatable("config.pronemod." + id).append(": ").append(value);
    }

    private int rowIndex;
    private int rowH = 24;
    private int top = 36;

    private int colX(int i) {
        return width / 2 - 155 + (i % 2) * 160;
    }

    private int rowY(int i) {
        return top + (i / 2) * rowH;
    }

    @Override
    protected void init() {
        adders.clear();
        rowIndex = 0;
        // On your screen
        toggle("lookPull", () -> cfg.lookPull, v -> cfg.lookPull = v);
        slider("pullStrength", 25, 200, "%", () -> cfg.pullStrength, v -> cfg.pullStrength = v);
        toggle("talkPrompt", () -> cfg.talkPrompt, v -> cfg.talkPrompt = v);
        slider("holdTicks", 6, 40, " ticks", () -> cfg.holdTicks, v -> cfg.holdTicks = v);
        toggle("tickSounds", () -> cfg.tickSounds, v -> cfg.tickSounds = v);
        toggle("reduceMotion", () -> cfg.reduceMotion, v -> cfg.reduceMotion = v);
        // In the world
        toggle("nod", () -> cfg.nod, v -> cfg.nod = v);
        toggle("shove", () -> cfg.shove, v -> cfg.shove = v);
        toggle("callGolem", () -> cfg.callGolem, v -> cfg.callGolem = v);
        toggle("walkAway", () -> cfg.walkAway, v -> cfg.walkAway = v);
        toggle("groups", () -> cfg.groups, v -> cfg.groups = v);
        toggle("roaming", () -> cfg.roaming, v -> cfg.roaming = v);
        slider("groupFrequency", 0, 100, "%", () -> cfg.groupFrequency, v -> cfg.groupFrequency = v);
        slider("chatRange", 8, 64, " blocks", () -> cfg.chatRange, v -> cfg.chatRange = v);
        int rows = (adders.size() + 1) / 2;
        rowH = Math.max(21, Math.min(24, (height - 36 - 36) / Math.max(1, rows)));
        adders.forEach(Runnable::run);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 100, height - 28, 200, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, width / 2, 14, 0xFFFFFFFF);
    }

    @Override
    public void onClose() {
        ProneConfig.save();
        minecraft.setScreen(parent);
    }
}
