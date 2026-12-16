package com.pronemod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Prone's settings, saved as config/pronemod.json. The client settings (the first group) only matter on your own
 * computer; the world settings (the second group) are read by whoever runs the world: your game in single player,
 * the server's copy of this file on a dedicated server. Edit them in game with /pronemod or the Prone settings key.
 */
public final class ProneConfig {
    // ---- on your screen ----
    /** The gentle pull of your view toward the villager you're talking to, and how strong it is (percent). */
    public boolean lookPull = true;
    public int pullStrength = 100;
    /** The floating key prompt beside a villager, and how long you hold the Talk key (ticks, 20 = one second). */
    public boolean talkPrompt = true;
    public int holdTicks = 14;
    /** Little clicks while the ring fills, and a cue when someone can't talk right now. */
    public boolean tickSounds = true;
    /** No sliding popup, no look pull, no nodding: everything just appears and stays still. */
    public boolean reduceMotion = false;
    /** Where villager talk shows up: 0 = chat, 1 = subtitles at the bottom of the screen, 2 = both. */
    public int talkDisplay = 1;
    /** Overheard chatter between villagers also goes in chat (it's always shown as subtitles). */
    public boolean overheardInChat = false;
    /** Subtitle size, percent. */
    public int subtitleScale = 100;

    // ---- in the world ----
    public boolean nod = true;
    public boolean shove = true;
    public boolean callGolem = true;
    public boolean walkAway = true;
    /** Villagers form small groups, and roam and hang out along the roads. */
    public boolean groups = true;
    public boolean roaming = true;
    /** How often villagers gather in groups, 0 (never) to 100 (as often as possible). */
    public int groupFrequency = 30;
    /** How far (blocks) a conversation can be heard. */
    public int chatRange = 24;
    /** Villagers walk tagged routes along the roads (an evening stroll, a market run, a curious wander...). */
    public boolean routes = true;
    /** How fast villagers walk when they aren't in a hurry, percent of normal (they still run from danger). */
    public int walkPace = 80;
    /** Villagers you pass talk among themselves, and you overhear it. */
    public boolean overheard = true;
    /** How far (blocks) from a player villagers do group, route and chatter work; less is lighter. */
    public int activeRange = 40;
    /** The most hangouts going at once. */
    public int maxHangouts = 4;
    /** Percent chance per check (every 10 s, per player) that a village with spare beds gets a new villager. 0 = vanilla. */
    public int villagerSpawnRate = 15;
    /** Villagers who like you sometimes start a conversation. */
    public boolean villagersApproach = true;
    /** Random events: a beggar, a lost keepsake, a villager in a mood. How many at once, and minutes between them. */
    public boolean events = true;
    /** Read your own dialogue files from config/pronemod/dialogue/ (restart or /prone reload to pick up changes). */
    public boolean customDialogue = true;
    public int maxEvents = 2;
    public int eventGap = 6;
    /** Lighter on the CPU: checks run half as often and fewer things start each tick. */
    public boolean performanceMode = false;

    /** Ticks between the periodic checks (doubled in performance mode). */
    public int every(int ticks) {
        return performanceMode ? ticks * 2 : ticks;
    }

    /** How many things may start per check (halved in performance mode). */
    public int budget(int n) {
        return performanceMode ? Math.max(1, n / 2) : n;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static ProneConfig instance = new ProneConfig();

    public static ProneConfig get() {
        return instance;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("pronemod.json");
    }

    public static void load() {
        Path path = file();
        if (Files.exists(path)) {
            try (Reader in = Files.newBufferedReader(path)) {
                ProneConfig read = GSON.fromJson(in, ProneConfig.class);
                if (read != null) {
                    instance = read;
                }
            } catch (Exception e) {
                ProneMod.LOG.warn("Couldn't read pronemod.json, using defaults", e);
            }
        }
        instance.clamp();
        save(); // writes any settings added since the file was made
    }

    public static void save() {
        instance.clamp();
        try (Writer out = Files.newBufferedWriter(file())) {
            GSON.toJson(instance, out);
        } catch (IOException e) {
            ProneMod.LOG.warn("Couldn't save pronemod.json", e);
        }
    }

    private void clamp() {
        pullStrength = Math.max(25, Math.min(200, pullStrength));
        holdTicks = Math.max(6, Math.min(40, holdTicks));
        groupFrequency = Math.max(0, Math.min(100, groupFrequency));
        chatRange = Math.max(8, Math.min(64, chatRange));
        talkDisplay = Math.max(0, Math.min(2, talkDisplay));
        subtitleScale = Math.max(50, Math.min(200, subtitleScale));
        walkPace = Math.max(50, Math.min(100, walkPace));
        activeRange = Math.max(16, Math.min(96, activeRange));
        maxHangouts = Math.max(0, Math.min(12, maxHangouts));
        villagerSpawnRate = Math.max(0, Math.min(100, villagerSpawnRate));
        maxEvents = Math.max(0, Math.min(6, maxEvents));
        eventGap = Math.max(1, Math.min(30, eventGap));
    }
}
