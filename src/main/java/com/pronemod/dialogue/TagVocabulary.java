package com.pronemod.dialogue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Every condition key a dialogue row can use, and the values each can ever have. The game checks imported banks
 * against it (a typo'd tag is reported instead of silently never matching) and so do the test tools.
 */
public final class TagVocabulary {
    private TagVocabulary() {
    }

    public static final String[] JOBS = {"none", "nitwit", "armorer", "butcher", "cartographer", "cleric", "farmer",
            "fisherman", "fletcher", "leatherworker", "librarian", "mason", "shepherd", "toolsmith", "weaponsmith"};

    /** What the game turns each kind of held item into (an item can give several tags). */
    public static final String[][] ITEMS = {
            {"none"}, {"meat_cooked"}, {"meat_raw"}, {"burger"}, {"bacon"}, {"marshmallow"},
            {"marshmallow_golden"}, {"marshmallow_burnt"}, {"rotten_flesh"}, {"knife"}, {"sword"},
            {"sword", "sword_diamond"}, {"sword", "sword_netherite"}, {"bow"}, {"axe"}, {"explosive"},
            {"emerald"}, {"diamond"}, {"gold"}, {"golden_apple"}, {"flower"}, {"bread"}, {"wheat"}, {"cake"},
            {"sweets"}, {"book"}, {"book", "enchanted_book"}, {"fishing_rod"}, {"pickaxe"},
            {"pickaxe", "pickaxe_diamond"}, {"hoe"}, {"potion"}, {"map"}, {"map", "compass"}, {"fish"}, {"egg"},
            {"torch"}, {"milk"}, {"bone_meal"}, {"stick"}, {"coal"}, {"iron"}, {"chestplate"}, {"ender_pearl"},
            {"flint"}, {"dragon_egg"}, {"leather"}, {"saddle"}, {"clay"}, {"stone_bricks"}, {"shears"}, {"wool"}, {"composter"},
            {"lectern"}, {"pumpkin"}, {"other"}};

    /**
     * How a line sounds. Written as tone=warm,wry on a row (one or two per line); never a condition, so it can't
     * keep a line from being used.
     *   warm     kind, glad to see you          earnest  plain and sincere        playful  light, teasing, upbeat
     *   wry      dry, sarcastic, deadpan        sly      scheming, knowing         gruff    grumpy, rough-edged
     *   proud    boastful, self-important       anxious  nervous, hushed, fretful  wistful  nostalgic, a little sad
     *   curt     short, dismissive
     */
    public static final Set<String> TONES = set("warm", "earnest", "playful", "wry", "sly", "gruff", "proud",
            "anxious", "wistful", "curt");

    public static String[] withShady(String[] jobs) {
        String[] all = Arrays.copyOf(jobs, jobs.length + 1);
        all[jobs.length] = "shady";
        return all;
    }

    public static Set<String> set(String... values) {
        return new HashSet<String>(Arrays.asList(values));
    }

    /** Conditions the picker itself reads, which a row never sets: scenario ids are open-ended, so anything goes. */
    public static final Map<String, Set<String>> VOCAB = new HashMap<String, Set<String>>();

    static {
        VOCAB.put("mood", set("friendly", "neutral", "annoyed", "furious"));
        VOCAB.put("age", set("adult", "baby"));
        VOCAB.put("job", set(withShady(JOBS)));
        Set<String> held = new HashSet<String>();
        for (String[] item : ITEMS) {
            held.addAll(Arrays.asList(item));
        }
        VOCAB.put("held", held);
        VOCAB.put("state", set("prone", "sitting", "seated", "by_campfire", "sneaking", "low_health", "hungry",
                "burning", "wet", "pumpkin_head", "diamond_armor", "no_armor", "mounted"));
        VOCAB.put("time", set("day", "night"));
        VOCAB.put("weather", set("clear", "rain", "thunder"));
        VOCAB.put("near", set("zombie", "golem"));
        VOCAB.put("history", set("first_meeting", "shopped", "witnessed", "rude", "regular", "heard_bad", "heard_good"));
        VOCAB.put("group", set("pair", "trio", "quad"));
        VOCAB.put("cause", set("player", "monster"));
        VOCAB.put("personality", set("cheerful", "grumpy", "shy", "chatty", "proud"));
        VOCAB.put("last", set("greet", "antagonize", "none"));
        VOCAB.put("humor", set("dry", "sincere"));
        VOCAB.put("callback", set("sword", "bow", "axe", "emerald", "diamond", "flower", "bread", "book", "map",
                "fishing_rod", "pickaxe", "fish", "cake", "torch", "shears", "potion", "hoe", "golden_apple"));
        // random-event tags (events.txt, scenarios.txt)
        VOCAB.put("event", new HashSet<String>(Scenario.CATEGORIES));
        VOCAB.put("past", new HashSet<String>(Scenario.CATEGORIES));
        VOCAB.put("outcome", new HashSet<String>(Scenario.OUTCOMES));
        VOCAB.put("mechanic", new HashSet<String>(Scenario.MECHANICS));
        VOCAB.put("choice", set("a", "b"));
        VOCAB.put("biome", new HashSet<String>(Scenario.BIOMES));
        VOCAB.put("scenario", new HashSet<String>());
        VOCAB.put("awkward", set("mild", "very"));
        VOCAB.put("chase", set("you", "it"));
        VOCAB.put("dealer", set("smooth", "twitchy", "showman"));
        VOCAB.put("lean", set("warm", "cool"));
        // what's still pending between them (Intent.java): still sore, shaken after a threat, thawing after an apology, warm after kindness
        VOCAB.put("feel", set("sore", "shaken", "thawing", "warm"));
        // second-hand news about the player (Gossip.java), and whose story it was ({victim} in the text)
        VOCAB.put("gossip", set("threat", "hit", "rude", "kind", "apology"));
        // what the player did in their latest line, for a villager's second thought (beat)
        // a question the villager just put to the player (Questions.java), so the player's next line answers it
        VOCAB.put("asked", set("how_you", "offer", "agree", "request", "open", "yesno", "rhetorical"));
        VOCAB.put("did", set("threat", "rude", "apology", "excuse", "kind", "food", "kept_item"));
        // the route tags (RouteTag.java)
        VOCAB.put("route", set("curious_wander", "evening_stroll", "morning_rounds", "market_run", "well_visit", "gossip_circuit", "long_way_home", "field_check", "fence_inspection", "garden_admirer", "sunset_watcher", "bell_loiterer", "errand_runner", "window_shopper", "edge_patrol", "riverside_walk", "square_lap", "neighbourly_visits", "shortcut_taker", "dawdler", "pacer", "stargazer", "rain_walker", "rain_dodger", "busybody", "side_street_shuffle", "main_road_parade", "lost_again", "supply_run", "workshop_hop", "bench_warmer", "night_owl", "early_bird", "lunch_break", "flower_picker", "crop_counter", "golem_fan", "cat_chaser"));
    }

    /** Keys whose values are made up by the bank itself (a line can set=story:x), so any value is fine. */
    public static final Set<String> OPEN = set("story", "ask", "thread", "scenario");

    /** Null if the row's key=value pair can be true, otherwise what's wrong with it. */
    public static String check(String key, String value) {
        if (OPEN.contains(key)) {
            return null;
        }
        Set<String> known = VOCAB.get(key);
        if (known == null) {
            return "unknown condition key '" + key + "'";
        }
        if (known.contains(value)) {
            return null;
        }
        return key + "=" + value + " is never true";
    }
}
