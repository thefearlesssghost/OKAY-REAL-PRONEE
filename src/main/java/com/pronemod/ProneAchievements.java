package com.pronemod;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.stats.Achievement;
import net.minecraftforge.common.AchievementPage;

/**
 * The mod's achievements, on their own "Prone" page of the achievements screen.
 *
 *   Get Down! ── Army Crawl          Take a Seat
 *   Bring Home the Bacon ── Sizzle
 *   Order Up! ── Triple Decker ── Full Stack
 *   Gather Round ── Camp Cook ── Golden Brown
 *        │      └── Smoke Signals
 *        └── Warm Hands ── Campfire Stories
 *   Good Neighbor     Run Out of Town   (Greet and Antagonize)
 */
public final class ProneAchievements {
    /** Blocks you need to crawl (in one session) for Army Crawl. */
    public static final double CRAWL_DISTANCE = 50.0D;

    public static Achievement getDown;
    public static Achievement armyCrawl;
    public static Achievement takeASeat;
    public static Achievement bacon;
    public static Achievement sizzle;
    public static Achievement orderUp;
    public static Achievement tripleDecker;
    public static Achievement fullStack;
    public static Achievement gatherRound;
    public static Achievement campCook;
    public static Achievement smokeSignals;
    public static Achievement goldenBrown;
    public static Achievement warmHands;
    public static Achievement campfireStories;
    public static Achievement goodNeighbor;
    public static Achievement runOutOfTown;

    private ProneAchievements() {
    }

    public static void init() {
        getDown = make("get_down", 0, 0, new ItemStack(Items.leather_boots), null);
        armyCrawl = make("army_crawl", 2, 0, new ItemStack(Items.leather_chestplate), getDown);
        takeASeat = make("take_a_seat", 5, 0, new ItemStack(Blocks.oak_stairs), null);
        bacon = make("bacon", 0, 2, new ItemStack(ProneMod.rawBacon), null);
        sizzle = make("sizzle", 2, 2, new ItemStack(ProneMod.cookedBacon), bacon);
        orderUp = make("order_up", 0, 4, new ItemStack(ProneMod.burger), null);
        tripleDecker = make("triple_decker", 2, 4, new ItemStack(ProneMod.baconBurger), orderUp);
        fullStack = make("full_stack", 4, 4, new ItemStack(ProneMod.baconBurger), tripleDecker);
        fullStack.setSpecial();
        gatherRound = make("gather_round", 0, 6, new ItemStack(ProneMod.campfire), null);
        campCook = make("camp_cook", 2, 6, new ItemStack(Items.cooked_porkchop), gatherRound);
        smokeSignals = make("smoke_signals", 2, 8, new ItemStack(Blocks.hay_block), gatherRound);
        goldenBrown = make("golden_brown", 4, 6, new ItemStack(ProneMod.marshmallowGolden), campCook);
        warmHands = make("warm_hands", 0, 10, new ItemStack(ProneMod.logSeat), gatherRound);
        campfireStories = make("campfire_stories", 2, 10, new ItemStack(ProneMod.logSeat, 1, 5), warmHands);
        campfireStories.setSpecial();
        goodNeighbor = make("good_neighbor", 5, 2, new ItemStack(Items.emerald), null);
        runOutOfTown = make("run_out_of_town", 5, 4, new ItemStack(Items.rotten_flesh), null);

        AchievementPage.registerAchievementPage(new AchievementPage(ProneMod.NAME,
                getDown, armyCrawl, takeASeat, bacon, sizzle, orderUp, tripleDecker, fullStack,
                gatherRound, campCook, smokeSignals, goldenBrown, warmHands, campfireStories, goodNeighbor, runOutOfTown));
    }

    private static Achievement make(String name, int column, int row, ItemStack icon, Achievement parent) {
        Achievement a = new Achievement("achievement.pronemod." + name, "pronemod." + name, column, row, icon, parent);
        if (parent == null) {
            a.initIndependentStat();
        }
        return a.registerStat();
    }
}
