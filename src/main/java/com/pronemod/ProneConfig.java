package com.pronemod;

import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import java.io.File;

/**
 * config/pronemod.cfg, also editable in game from Mods > Prone > Config.
 *
 * Gameplay settings are the server's: in multiplayer the server tells clients what it uses for seats.
 * Food values are read once at startup, because they're baked into the items.
 */
public final class ProneConfig {
    public static final String GENERAL = "general";
    public static final String FOOD = "food";
    public static final String CAMPFIRE = "campfire";
    public static final String VILLAGERS = "villagers";

    public static Configuration config;

    // general
    public static boolean crawlAnimation = true;
    public static boolean seats = true;
    public static boolean seatsNeedEmptyHand = false;
    public static boolean proneStealth = true;
    public static double proneSpotRange = 6.0D;
    public static boolean steadyAim = true;

    // food
    public static int burgerHunger = 10;
    public static int baconHunger = 3;
    public static float baconChance = 0.6F;

    // campfire
    public static int campfireCookSeconds = 30;
    public static boolean campfireHurts = true;
    public static boolean campfireSmoke = true;
    public static boolean campfireWarmth = true;

    // villagers
    public static boolean villagerChat = true;
    public static boolean villagerGrudges = true;

    private ProneConfig() {
    }

    public static void load(File file) {
        config = new Configuration(file);
        config.load();
        sync();
    }

    /** Reads every value (adding any that are missing to the file) and saves if anything changed. */
    public static void sync() {
        config.setCategoryComment(GENERAL, "Poses, seats, and sneaking around while prone");
        config.setCategoryComment(FOOD, "Burgers and bacon");
        config.setCategoryComment(CAMPFIRE, "The campfire");

        crawlAnimation = prop(config.get(GENERAL, "crawlAnimation", true,
                "Animate arms and legs while crawling (only changes how things look, so each player can choose)."))
                .getBoolean();
        seats = prop(config.get(GENERAL, "seats", true,
                "Right-click stairs or a slab to sit on it. Sneak + right-click still uses the block as normal."))
                .getBoolean();
        seatsNeedEmptyHand = prop(config.get(GENERAL, "seatsNeedEmptyHand", false,
                "Only sit when your hand is empty, so building with stairs and slabs never sits you down."))
                .getBoolean();
        proneStealth = prop(config.get(GENERAL, "proneStealth", true,
                "Monsters have a hard time spotting you while you're prone: they only notice you up close."))
                .getBoolean();
        proneSpotRange = prop(config.get(GENERAL, "proneSpotRange", 6.0D,
                "How close (in blocks) a monster has to be to notice you while you're prone.", 1.0D, 64.0D))
                .getDouble();
        steadyAim = prop(config.get(GENERAL, "steadyAim", true,
                "Arrows you shoot while prone fly exactly where you aim, with none of the usual random spread."))
                .getBoolean();

        burgerHunger = prop(config.get(FOOD, "burgerHunger", 10,
                "Hunger a burger fills (2 = one drumstick). Placed stacks are worth everything that went into them.", 1, 20))
                .setRequiresMcRestart(true).getInt();
        baconHunger = prop(config.get(FOOD, "cookedBaconHunger", 3,
                "Hunger a rasher of cooked bacon fills. A bacon burger is a burger plus a rasher.", 1, 20))
                .setRequiresMcRestart(true).getInt();
        baconChance = (float) prop(config.get(FOOD, "baconDropChance", 0.6D,
                "Chance that a pig killed with the kitchen knife drops bacon.", 0.0D, 1.0D))
                .getDouble();

        campfireCookSeconds = prop(config.get(CAMPFIRE, "cookSeconds", 30,
                "Seconds food takes to cook on a campfire. Bacon is thin, so it takes half as long.", 1, 600))
                .getInt();
        campfireHurts = prop(config.get(CAMPFIRE, "burnsMobs", true,
                "Standing in a lit campfire hurts (half a heart every half second), like modern Minecraft."))
                .getBoolean();
        campfireSmoke = prop(config.get(CAMPFIRE, "smoke", true,
                "Show the rising column of smoke (only changes how things look, so each player can choose)."))
                .getBoolean();
        campfireWarmth = prop(config.get(CAMPFIRE, "warmth", true,
                "Sitting or lying by a lit campfire slowly heals you; three or more people around one fire heal faster."))
                .getBoolean();

        config.setCategoryComment(VILLAGERS, "Greet and Antagonize");
        villagerChat = prop(config.get(VILLAGERS, "greetAndAntagonize", true,
                "Look at a villager and press Greet (G) or Antagonize (H) to talk to them in chat."))
                .getBoolean();
        villagerGrudges = prop(config.get(VILLAGERS, "grudges", true,
                "Villagers you've been rude to refuse to trade with you, and run from you if you keep it up."))
                .getBoolean();

        if (config.hasChanged()) {
            config.save();
        }
    }

    /** Gives the option a translated name in the in-game config screen. */
    private static Property prop(Property property) {
        return property.setLanguageKey("pronemod.config." + property.getName());
    }
}
