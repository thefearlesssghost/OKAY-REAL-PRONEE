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

    /** A button that steps through a few named choices (config.pronemod.<id>.<n>). */
    private void cycle(String id, int count, IntSupplier get, IntConsumer set) {
        adders.add(() -> {
            int i = rowIndex++;
            addRenderableWidget(Button.builder(label(id, Component.translatable("config.pronemod." + id + "." + get.getAsInt())),
                    button -> {
                        set.accept((get.getAsInt() + 1) % count);
                        button.setMessage(label(id, Component.translatable("config.pronemod." + id + "." + get.getAsInt())));
                    }).bounds(colX(i), rowY(i), 150, 20).build());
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
        toggle("villagersApproach", () -> cfg.villagersApproach, v -> cfg.villagersApproach = v);
        slider("holdTicks", 6, 40, " ticks", () -> cfg.holdTicks, v -> cfg.holdTicks = v);
        toggle("tickSounds", () -> cfg.tickSounds, v -> cfg.tickSounds = v);
        toggle("reduceMotion", () -> cfg.reduceMotion, v -> cfg.reduceMotion = v);
        cycle("talkDisplay", 3, () -> cfg.talkDisplay, v -> cfg.talkDisplay = v);
        slider("subtitleScale", 50, 200, "%", () -> cfg.subtitleScale, v -> cfg.subtitleScale = v);
        toggle("overheardInChat", () -> cfg.overheardInChat, v -> cfg.overheardInChat = v);
        // In the world
        toggle("nod", () -> cfg.nod, v -> cfg.nod = v);
        toggle("shove", () -> cfg.shove, v -> cfg.shove = v);
        toggle("callGolem", () -> cfg.callGolem, v -> cfg.callGolem = v);
        toggle("walkAway", () -> cfg.walkAway, v -> cfg.walkAway = v);
        toggle("groups", () -> cfg.groups, v -> cfg.groups = v);
        toggle("roaming", () -> cfg.roaming, v -> cfg.roaming = v);
        slider("groupFrequency", 0, 100, "%", () -> cfg.groupFrequency, v -> cfg.groupFrequency = v);
        slider("chatRange", 8, 64, " blocks", () -> cfg.chatRange, v -> cfg.chatRange = v);
        toggle("routes", () -> cfg.routes, v -> cfg.routes = v);
        slider("walkPace", 50, 100, "%", () -> cfg.walkPace, v -> cfg.walkPace = v);
        toggle("overheard", () -> cfg.overheard, v -> cfg.overheard = v);
        slider("activeRange", 16, 96, " blocks", () -> cfg.activeRange, v -> cfg.activeRange = v);
        slider("maxHangouts", 0, 12, "", () -> cfg.maxHangouts, v -> cfg.maxHangouts = v);
        slider("villagerSpawnRate", 0, 100, "%", () -> cfg.villagerSpawnRate, v -> cfg.villagerSpawnRate = v);
        toggle("events", () -> cfg.events, v -> cfg.events = v);
        toggle("customDialogue", () -> cfg.customDialogue, v -> cfg.customDialogue = v);
        adders.add(() -> {
            int i = rowIndex++;
            addRenderableWidget(Button.builder(Component.translatable("config.pronemod.import"), b -> importFiles(null))
                    .bounds(colX(i), rowY(i), 150, 20)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(
                            Component.translatable("config.pronemod.import.tip"))).build());
        });
        slider("maxEvents", 0, 6, "", () -> cfg.maxEvents, v -> cfg.maxEvents = v);
        slider("eventGap", 1, 30, " min", () -> cfg.eventGap, v -> cfg.eventGap = v);
        toggle("performanceMode", () -> cfg.performanceMode, v -> cfg.performanceMode = v);
        int rows = (adders.size() + 1) / 2;
        rowH = Math.max(21, Math.min(24, (height - 36 - 36) / Math.max(1, rows)));
        if (top + rows * rowH > height - 34) {
            // a short window: squeeze the rows (buttons overlap slightly rather than going off screen)
            top = 26;
            rowH = Math.max(14, (height - 26 - 34) / Math.max(1, rows));
        } else {
            top = 36;
        }
        adders.forEach(Runnable::run);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 100, height - 28, 200, 20).build());
    }

    private Component status = Component.empty();

    private void importFiles(List<java.nio.file.Path> files) {
        String[] r = com.pronemod.DialogueImport.run(files).split("\\|", -1);
        status = switch (r[0]) {
            case "ok" -> Component.translatable("config.pronemod.import.done", r[1], r[2], r[3]);
            case "none" -> Component.translatable("config.pronemod.import.none", r[1]);
            default -> Component.translatable("config.pronemod.import.error", r.length > 1 ? r[1] : "?");
        };
    }

    /** Drop plain-sentence .txt files onto the settings screen to import them. */
    @Override
    public void onFilesDrop(List<java.nio.file.Path> paths) {
        importFiles(paths);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, width / 2, 14, 0xFFFFFFFF);
        g.drawCenteredString(font, status, width / 2, height - 42, 0xFFFFFF55);
    }

    @Override
    public void onClose() {
        ProneConfig.save();
        minecraft.setScreen(parent);
    }
}
