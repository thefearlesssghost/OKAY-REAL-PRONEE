import com.pronemod.dialogue.DialogueBank;
import com.pronemod.dialogue.DialogueLine;
import com.pronemod.dialogue.DialogueSelector;
import com.pronemod.dialogue.Facts;

import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/**
 * The context simulation loop for the villager line bank. Pure Java, no Minecraft needed:
 *
 *   javac -d build/sim src/main/java/com/pronemod/dialogue/*.java tools/DialogueSim.java
 *   java -cp build/sim DialogueSim src/main/resources/assets/pronemod/dialogue/lines.txt [generations] [report.md]
 *
 * 1. Lint: every tag in lines.txt must be one the game can produce (typos make a line silently unreachable).
 * 2. Tune: a small population of picker settings (DialogueSelector.Tuning) is run through random villager
 *    conversations every generation (random job, age, mood, held item, pose, weather, time, threats, history),
 *    scored, and the best are kept and mutated. Every candidate in a generation sees the same conversations,
 *    so they're compared fairly; each generation draws new ones, so nothing wins on a lucky draw.
 * 3. Validate: one long run with the winner (and with the old "best line within 1 point" picker for
 *    comparison), and a report of what never got said.
 *
 * Consistency (must hold, heavily penalised if not):
 *   - urgent things (fire, zombie, witnessed) always get an urgent line          (hard rule in the picker)
 *   - a specific remark gets an exact answer when one exists                     (hard rule in the picker)
 *   - when a reply that mentions your situation exists, one is picked most of the time  (>= 60%)
 *   - your own lines bring up your situation most of the time when they can            (>= 60%)
 *   - a villager almost never repeats something it said in its last 8 lines            (<= 2%)
 *   - the single best-scoring reply still comes up a fair share of the time            (>= 35%)
 * Variety (maximised): how many different lines get said, how evenly, and how often it's NOT the top line.
 */
public final class DialogueSim {

    // ---------------------------------------------------------------- the game's tag vocabulary

    static String[] withShady(String[] jobs) {
        String[] all = java.util.Arrays.copyOf(jobs, jobs.length + 1);
        all[jobs.length] = "shady";
        return all;
    }

    static final String[] JOBS = {"none", "nitwit", "armorer", "butcher", "cartographer", "cleric", "farmer",
            "fisherman", "fletcher", "leatherworker", "librarian", "mason", "shepherd", "toolsmith", "weaponsmith"};

    /** What the game turns each kind of held item into (an item can give several tags). */
    static final String[][] ITEMS = {
            {"none"}, {"meat_cooked"}, {"meat_raw"}, {"burger"}, {"bacon"}, {"marshmallow"},
            {"marshmallow_golden"}, {"marshmallow_burnt"}, {"rotten_flesh"}, {"knife"}, {"sword"},
            {"sword", "sword_diamond"}, {"sword", "sword_netherite"}, {"bow"}, {"axe"}, {"explosive"},
            {"emerald"}, {"diamond"}, {"gold"}, {"golden_apple"}, {"flower"}, {"bread"}, {"wheat"}, {"cake"},
            {"sweets"}, {"book"}, {"book", "enchanted_book"}, {"fishing_rod"}, {"pickaxe"},
            {"pickaxe", "pickaxe_diamond"}, {"hoe"}, {"potion"}, {"map"}, {"map", "compass"}, {"fish"}, {"egg"},
            {"torch"}, {"milk"}, {"bone_meal"}, {"stick"}, {"coal"}, {"iron"}, {"chestplate"}, {"ender_pearl"},
            {"flint"}, {"leather"}, {"saddle"}, {"clay"}, {"stone_bricks"}, {"shears"}, {"wool"}, {"composter"},
            {"lectern"}, {"pumpkin"}, {"other"}};

    static final Map<String, Set<String>> VOCAB = new HashMap<String, Set<String>>();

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
        VOCAB.put("event", set("requests", "trade", "drama", "comedy", "mystery", "nature", "danger"));
        VOCAB.put("past", set("requests", "trade", "drama", "comedy", "mystery", "nature", "danger"));
        VOCAB.put("outcome", set("helped", "refused", "failed"));
        VOCAB.put("mechanic", set("carry", "find", "supply", "escort", "choice"));
        VOCAB.put("choice", set("a", "b"));
        VOCAB.put("biome", set("plains", "forest", "desert", "snow", "taiga", "savanna", "jungle", "swamp",
                "badlands", "mountain", "shore"));
        VOCAB.put("scenario", new HashSet<String>());
        VOCAB.put("awkward", set("mild", "very"));
        VOCAB.put("chase", set("you", "it"));
        VOCAB.put("dealer", set("smooth", "twitchy", "showman"));
        VOCAB.put("lean", set("warm", "cool"));
        // the route tags (RouteTag.java)
        VOCAB.put("route", set("curious_wander", "evening_stroll", "morning_rounds", "market_run", "well_visit", "gossip_circuit", "long_way_home", "field_check", "fence_inspection", "garden_admirer", "sunset_watcher", "bell_loiterer", "errand_runner", "window_shopper", "edge_patrol", "riverside_walk", "square_lap", "neighbourly_visits", "shortcut_taker", "dawdler", "pacer", "stargazer", "rain_walker", "rain_dodger", "busybody", "side_street_shuffle", "main_road_parade", "lost_again", "supply_run", "workshop_hop", "bench_warmer", "night_owl", "early_bird", "lunch_break", "flower_picker", "crop_counter", "golem_fan", "cat_chaser"));
    }

    static Set<String> set(String... values) {
        return new HashSet<String>(Arrays.asList(values));
    }

    // ---------------------------------------------------------------- random situations

    static final String[] STATES = {"prone", "sitting", "seated", "by_campfire", "sneaking", "low_health",
            "hungry", "burning", "wet", "pumpkin_head", "mounted"};
    static final double[] STATE_CHANCE = {0.08, 0.06, 0.05, 0.07, 0.07, 0.06, 0.08, 0.02, 0.08, 0.04, 0.04};

    /** A villager's opinion of you, -10..10, like VillagerMemory: 30% friendly, 35% neutral, 25% annoyed, 10% furious. */
    static int pickScore(Random r) {
        double x = r.nextDouble();
        return x < 0.30 ? 4 + r.nextInt(7) : x < 0.65 ? -2 + r.nextInt(6) : x < 0.90 ? -6 + r.nextInt(4)
                : -10 + r.nextInt(4);
    }

    /** VillagerMemory.mood: friendly >= 4, furious <= -7, annoyed <= -3. */
    static String mood(int score) {
        return score >= 4 ? "friendly" : score <= -7 ? "furious" : score <= -3 ? "annoyed" : "neutral";
    }

    /** The player's situation for one exchange. Mood, job and age are the villager's, filled in by the caller. */
    static Facts situation(Random r, String job, String age, String mood) {
        Facts f = new Facts();
        f.add("job", job).add("age", age).add("mood", mood);
        String[] item = r.nextDouble() < 0.35 ? ITEMS[0] : ITEMS[1 + r.nextInt(ITEMS.length - 1)];
        for (String tag : item) {
            f.add("held", tag);
        }
        for (int i = 0; i < STATES.length; i++) {
            if (r.nextDouble() < STATE_CHANCE[i]) {
                f.add("state", STATES[i]);
            }
        }
        double armor = r.nextDouble();
        if (armor < 0.30) {
            f.add("state", "no_armor");
        } else if (armor < 0.40) {
            f.add("state", "diamond_armor");
        }
        boolean night = r.nextDouble() < 0.4;
        f.add("time", night ? "night" : "day");
        double w = r.nextDouble();
        if (w < 0.08) {
            f.add("weather", "rain").add("weather", "thunder");
        } else {
            f.add("weather", w < 0.35 ? "rain" : "clear");
        }
        if (r.nextDouble() < (night ? 0.12 : 0.02)) {
            f.add("near", "zombie");
        }
        if (r.nextDouble() < 0.2) {
            f.add("near", "golem");
        }
        if (r.nextDouble() < 0.15) {
            f.add("history", "first_meeting");
        }
        if (r.nextDouble() < 0.3) {
            f.add("history", "shopped");
        }
        if (r.nextDouble() < 0.03) {
            f.add("history", "witnessed");
        }
        // what they remember about you (kept apart: you're either known as rude, a regular, or neither)
        double memory = r.nextDouble();
        if (memory < 0.06) {
            f.add("history", "rude");
        } else if (memory < 0.12) {
            f.add("history", "regular");
        }
        if (r.nextDouble() < 0.05) {
            f.add("history", "heard_bad");
        } else if (r.nextDouble() < 0.05) {
            f.add("history", "heard_good");
        }
        return f;
    }

    /** Lines a villager says on its own (not as an answer): their topics are listed under "topics villager". */
    static boolean isVillagerTopic(DialogueBank bank, DialogueLine reply) {
        List<String> own = bank.topicsByDir.get("villager");
        if (own == null) {
            return false;
        }
        for (String t : reply.topics) {
            if (own.contains(t)) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- one evaluation

    static final class Stats {
        long exchanges;
        long situationalAvailable, situationalPicked;
        long playerSituationAvailable, playerSituationPicked;
        long urgentAvailable, urgentPicked;
        long specificSaid, specificExact, specificNoExactExists;
        long bestPicked;
        long repeats, playerRepeats;
        long jobLineAvailable, jobLinePicked;
        long noReply;
        // Conversations
        long followUpsAsked, followUpsMatched, storiesOpened, goodbyes, dismissals, ignoredPresses;
        long conversations, conversationLengthSum, furiousEnds;
        // Expected values computed from the picker's actual weights (no sampling noise).
        double expSituation, expTop, expRepeat, expJob, expChoices;
        long repeatAvoidable;
        int[] replyCounts;
        int[] playerCounts;
        double fitness;

        Stats(int lines) {
            replyCounts = new int[lines];
            playerCounts = new int[lines];
        }

        double rate(long a, long b) {
            return b == 0 ? 1 : a / (double) b;
        }

        double situationRate() { return situationalAvailable == 0 ? 1 : expSituation / situationalAvailable; }
        double effectiveChoices() { return (exchanges - noReply) == 0 ? 0 : expChoices / (exchanges - noReply); }
        double playerSituationRate() { return rate(playerSituationPicked, playerSituationAvailable); }
        double urgentRate() { return rate(urgentPicked, urgentAvailable); }
        double exactRate() { return rate(specificExact, specificSaid - specificNoExactExists); }
        double bestShare() { return (exchanges - noReply) == 0 ? 1 : expTop / (exchanges - noReply); }
        double repeatRate() { return repeatAvoidable == 0 ? 0 : expRepeat / repeatAvoidable; }
        double sampledRepeatRate() { return rate(repeats, exchanges - noReply); }
        double playerRepeatRate() { return rate(playerRepeats, exchanges); }
        double jobLineRate() { return jobLineAvailable == 0 ? 0 : expJob / jobLineAvailable; }

        double coverage(int[] counts, int total) {
            int used = 0;
            for (int c : counts) {
                if (c > 0) {
                    used++;
                }
            }
            return used / (double) total;
        }

        double entropy(int[] counts, int total) {
            long sum = 0;
            for (int c : counts) {
                sum += c;
            }
            if (sum == 0) {
                return 0;
            }
            double h = 0;
            for (int c : counts) {
                if (c > 0) {
                    double p = c / (double) sum;
                    h -= p * Math.log(p);
                }
            }
            return h / Math.log(total);
        }
    }

    final DialogueBank bank;
    final int replyTotal;
    final int playerTotal;

    DialogueSim(DialogueBank bank) {
        this.bank = bank;
        int replies = 0;
        int players = 0;
        for (DialogueLine line : bank.lines) {
            if (line.kind == DialogueLine.Kind.REPLY) {
                replies++;
            } else if (line.isPlayerLine()) {
                players++;
            }
        }
        replyTotal = replies;
        playerTotal = players;
    }

    /** Runs `sessions` villagers through `perSession` exchanges each with one set of picker settings. */
    static final String[] PERSONALITIES = {"cheerful", "grumpy", "shy", "chatty", "proud"};

    /** Like VillagerMemory.patience. */
    static int patience(String personality, String mood) {
        int p = personality.equals("chatty") ? 9 : personality.equals("cheerful") ? 7
                : personality.equals("proud") ? 5 : personality.equals("grumpy") ? 4 : 3;
        if (mood.equals("friendly")) {
            p += 2;
        } else if (mood.equals("annoyed")) {
            p = Math.max(2, p - 2);
        }
        return p;
    }

    /** Like VillagerMemory.lean. */
    static String lean(int score) {
        if (!mood(score).equals("neutral")) {
            return null;
        }
        return score >= 2 ? "warm" : score <= -1 ? "cool" : null;
    }

    static String awkward(int streak) {
        return streak >= 5 ? "very" : streak >= 3 ? "mild" : null;
    }

    /** Greetings in a row before the current exchange (set by run, read by exchange). */
    int greetStreak;

    /** One player talking to one villager for a while, with conversations, stories, goodbyes and brush-offs. */
    Stats run(DialogueSelector.Tuning tuning, long seed, int sessions, int perSession) {
        DialogueSelector selector = new DialogueSelector(bank, tuning);
        Random world = new Random(seed);
        Random picks = new Random(seed * 31 + 7);
        Stats s = new Stats(bank.lines.size());
        for (int v = 0; v < sessions; v++) {
            boolean baby = world.nextDouble() < 0.12;
            String job = baby ? "none" : world.nextInt(12) == 0 ? "shady" : JOBS[world.nextInt(JOBS.length)];
            String age = baby ? "baby" : "adult";
            String dealer = job.equals("shady") ? new String[] {"smooth", "twitchy", "showman"}[world.nextInt(3)] : null;
            String personality = PERSONALITIES[world.nextInt(PERSONALITIES.length)];
            int wit = personality.equals("grumpy") ? 40 : personality.equals("proud") ? 30
                    : personality.equals("chatty") ? 25 : personality.equals("cheerful") ? 15 : 8;
            boolean humorous = world.nextInt(100) < wit;
            // some conversations happen mid-chase: you after it, or it after you
            // a quarter of conversations are with a villager standing in a group
            String groupKind = job.equals("shady") || world.nextDouble() >= 0.25 ? null
                    : new String[] {"pair", "pair", "pair", "trio", "trio", "quad"}[world.nextInt(6)];
            String chaseKind = world.nextDouble() < 0.12 ? (world.nextBoolean() ? "you" : "it") : null;
            int[] score = {pickScore(world)};
            ArrayDeque<Integer> villagerRecent = new ArrayDeque<Integer>();
            ArrayDeque<Integer> playerRecent = new ArrayDeque<Integer>();
            Facts f = situation(world, job, age, mood(score[0]));
            // conversation: exchanges, last thing said, open story and its questions asked, presses left ignored
            int exchanges = 0;
            String last = null;
            String story = null;
            int followUps = 0;
            int ignoring = 0;
            greetStreak = 0;
            for (int e = 0; e < perSession; e++) {
                if (e > 0 && world.nextDouble() < 0.3) {
                    f = situation(world, job, age, mood(score[0]));
                }
                if (world.nextDouble() < 0.08) {
                    score[0] = pickScore(world); // time passes
                    greetStreak = 0;
                }
                Facts now = f.copy();
                now.get("mood").clear();
                now.add("mood", mood(score[0]));
                now.add("personality", personality);
                now.add("humor", humorous ? "dry" : "sincere");
                if (dealer != null) {
                    now.add("dealer", dealer);
                }
                if (groupKind != null) {
                    now.add("group", groupKind);
                }
                if (chaseKind != null && !job.equals("shady")) {
                    now.add("chase", chaseKind);
                }
                now.add("last", last != null ? last : "none");
                if (story != null) {
                    now.add("story", story);
                }
                if (lean(score[0]) != null) {
                    now.add("lean", lean(score[0]));
                }
                if (awkward(greetStreak) != null) {
                    now.add("awkward", awkward(greetStreak));
                }
                double r = world.nextDouble();
                String dir = exchanges >= 2 && r < 0.15 ? "goodbye" : r < 0.6 ? "greet" : "antagonize";
                if (ignoring > 0) {
                    ignoring--;
                    greetStreak = dir.equals("greet") ? greetStreak + 1 : 0;
                    if (!dir.equals("goodbye")) {
                        s.ignoredPresses++;
                        DialogueLine line = selector.pickTopic(now, "ignoring", picks, villagerRecent);
                        if (line != null) {
                            s.replyCounts[line.id]++;
                            remember(villagerRecent, line.id);
                        }
                    }
                    continue;
                }
                if (dir.equals("goodbye") && exchanges == 0) {
                    dir = "greet";
                }
                String before = mood(score[0]);
                DialogueLine[] out = exchange(selector, s, now, dir, picks, villagerRecent, playerRecent, score,
                        personality);
                greetStreak = dir.equals("greet") ? greetStreak + 1 : 0;
                if (out == null) {
                    continue;
                }
                DialogueLine said = out[0];
                DialogueLine reply = out[1];
                String m = mood(score[0]);
                if (dir.equals("goodbye") || m.equals("furious")) {
                    if (dir.equals("goodbye")) {
                        s.goodbyes++;
                        s.conversations++;
                        s.conversationLengthSum += exchanges;
                    } else {
                        s.furiousEnds++;
                    }
                    exchanges = 0;
                    last = null;
                    story = null;
                    continue;
                }
                exchanges++;
                last = dir;
                if (said.conditions.containsKey("story") && ++followUps >= 2) {
                    story = null;
                }
                if (reply.sets.containsKey("story")) {
                    story = reply.sets.get("story");
                    followUps = 0;
                    s.storiesOpened++;
                } else if (!said.conditions.containsKey("story") && world.nextDouble() < 0.5) {
                    story = null; // the moment passed
                }
                boolean fedUp = dir.equals("antagonize") && before.equals("annoyed") && m.equals("annoyed");
                if (fedUp || exchanges >= patience(personality, m)) {
                    Facts after = now.copy();
                    after.get("mood").clear();
                    after.add("mood", m);
                    DialogueLine dismiss = selector.pickTopic(after, "dismiss", picks, villagerRecent);
                    if (dismiss != null) {
                        s.replyCounts[dismiss.id]++;
                        remember(villagerRecent, dismiss.id);
                    }
                    s.dismissals++;
                    s.conversations++;
                    s.conversationLengthSum += exchanges;
                    exchanges = 0;
                    last = null;
                    story = null;
                    ignoring = m.equals("annoyed") ? 2 : 1;
                }
            }
        }
        return s;
    }

    /** One exchange: what you say and what they say back. Returns {said, reply}, or null if nothing was said. */
    DialogueLine[] exchange(DialogueSelector sel, Stats s, Facts f, String dir, Random rand,
                  ArrayDeque<Integer> villagerRecent, ArrayDeque<Integer> playerRecent, int[] score,
                  String personality) {
        s.exchanges++;
        // What you say.
        boolean situationalExists = false;
        DialogueLine.Kind kind = dir.equals("greet") ? DialogueLine.Kind.GREET
                : dir.equals("goodbye") ? DialogueLine.Kind.GOODBYE : DialogueLine.Kind.ANTAGONIZE;
        boolean generalExists = false;
        for (DialogueLine line : bank.lines) {
            if (line.kind == kind && !line.conditions.containsKey("story") && f.get("story").isEmpty()
                    && DialogueSelector.holds(line, f, false)) {
                if (!DialogueSelector.isSituational(line)) {
                    generalExists = true;
                } else {
                    situationalExists = true;
                }
            }
        }
        DialogueLine said = sel.pickPlayerLine(f, dir, rand, playerRecent);
        if (said == null) {
            s.noReply++;
            return null;
        }
        if (situationalExists && generalExists) {
            s.playerSituationAvailable++;
            if (DialogueSelector.isSituational(said)) {
                s.playerSituationPicked++;
            }
        }
        if (playerRecent.contains(said.id)) {
            s.playerRepeats++;
        }
        // Like VillagerChat: your line changes their opinion before they answer.
        // (VillagerChat: insult -2, apology +3, greeting +1 at most once a minute)
        int insult = personality.equals("proud") ? -3 : personality.equals("cheerful") ? -1 : -2;
        int apology = personality.equals("grumpy") ? 2 : personality.equals("cheerful") ? 4 : 3;
        int by = dir.equals("goodbye") ? 0 : dir.equals("antagonize") ? insult
                : said.topic().equals("apology") ? apology : greetStreak >= 6 ? -1 : greetStreak >= 4 ? 0
                : rand.nextDouble() < 0.5 ? 1 : 0;
        score[0] = Math.max(-10, Math.min(10, score[0] + by));
        f = f.copy();
        f.get("mood").clear();
        f.add("mood", mood(score[0]));
        f.get("lean").clear();
        if (lean(score[0]) != null) {
            f.add("lean", lean(score[0]));
        }
        for (Map.Entry<String, String> e : said.sets.entrySet()) {
            f.add(e.getKey(), e.getValue());
        }
        remember(playerRecent, said.id);
        s.playerCounts[said.id]++;

        // What they say back.
        List<DialogueSelector.Option> options = sel.options(f, said, villagerRecent);
        DialogueLine reply = sel.pickReply(f, said, rand, villagerRecent);
        if (reply == null) {
            s.noReply++;
            return null;
        }
        if (said.conditions.containsKey("story")) {
            s.followUpsAsked++;
            Set<String> asked = reply.conditions.get("ask");
            if (asked == null || asked.contains(said.sets.get("ask"))) {
                s.followUpsMatched++;
            }
        }
        int best = Integer.MIN_VALUE;
        int replyScore = 0;
        double total = 0;
        for (DialogueSelector.Option o : options) {
            best = Math.max(best, o.score);
            total += o.weight;
            if (o.line == reply) {
                replyScore = o.score;
            }
        }
        double pTop = 0, pSituation = 0, pRecent = 0, pJob = 0, h = 0;
        boolean urgentOption = false, situationalOption = false, jobOption = false, freshOption = false;
        for (DialogueSelector.Option o : options) {
            double p = o.weight / total;
            if (o.score == best) {
                pTop += p;
            }
            if (mentionsSituation(o.line)) {
                situationalOption = true;
                pSituation += p;
            }
            if (o.line.conditions.containsKey("job")) {
                jobOption = true;
                pJob += p;
            }
            if (villagerRecent.contains(o.line.id)) {
                pRecent += p;
            } else {
                freshOption = true;
            }
            urgentOption |= DialogueSelector.isUrgentLine(o.line);
            if (p > 0) {
                h -= p * Math.log(p);
            }
        }
        s.expTop += pTop;
        s.expChoices += Math.exp(h);
        if (replyScore == best) {
            s.bestPicked++;
        }
        if (freshOption) {
            s.repeatAvoidable++;
            s.expRepeat += pRecent;
        }
        if (urgentOption) {
            s.urgentAvailable++;
            if (DialogueSelector.isUrgentLine(reply)) {
                s.urgentPicked++;
            }
        } else {
            if (situationalOption) {
                s.situationalAvailable++;
                s.expSituation += pSituation;
                if (mentionsSituation(reply)) {
                    s.situationalPicked++;
                }
            }
            if (jobOption) {
                s.jobLineAvailable++;
                s.expJob += pJob;
            }
            if (!bank.openTopics.contains(said.topic()) && !f.has("mood", "furious")) {
                s.specificSaid++;
                if (!exactExists(sel, f, said)) {
                    s.specificNoExactExists++;
                } else if (reply.topics.contains(said.topic())) {
                    s.specificExact++;
                }
            }
        }
        if (villagerRecent.contains(reply.id)) {
            s.repeats++;
        }
        remember(villagerRecent, reply.id);
        s.replyCounts[reply.id]++;
        return new DialogueLine[] {said, reply};
    }

    boolean exactExists(DialogueSelector sel, Facts f, DialogueLine said) {
        for (DialogueLine line : bank.lines) {
            if (line.kind == DialogueLine.Kind.REPLY && line.topics.contains(said.topic())
                    && DialogueSelector.holds(line, f, true)) {
                return true;
            }
        }
        return false;
    }

    /** A reply that refers to what's going on (not just the villager's own job or mood). */
    static boolean mentionsSituation(DialogueLine line) {
        for (String key : line.conditions.keySet()) {
            if (!key.equals("mood") && !key.equals("job") && !key.equals("age")) {
                return true;
            }
        }
        return false;
    }

    static void remember(ArrayDeque<Integer> recent, int id) {
        recent.addLast(id);
        while (recent.size() > 8) {
            recent.removeFirst();
        }
    }

    /** Consistency floors (see the class comment). */
    static final double SITUATION_FLOOR = 0.60;
    static final double PLAYER_SITUATION_FLOOR = 0.60;
    static final double TOP_FLOOR = 0.35;
    static final double REPEAT_CEILING = 0.02;

    double fitness(Stats s) {
        // Variety: how many lines are realistically in play each time (effective choices), how often it isn't
        // the top line, how much of the bank gets used at all, and the player's side of the same.
        double choices = Math.min(1, Math.log(s.effectiveChoices()) / Math.log(12));
        double notTop = 1 - s.bestShare();
        double coverage = s.coverage(s.replyCounts, replyTotal);
        double playerCoverage = s.coverage(s.playerCounts, playerTotal);
        double fit = 0.45 * choices + 0.20 * notTop + 0.15 * coverage + 0.10 * playerCoverage
                + 0.10 * s.jobLineRate();
        // Consistency: floors, not things to trade away for variety.
        fit -= 5 * Math.max(0, SITUATION_FLOOR - s.situationRate());
        fit -= 5 * Math.max(0, PLAYER_SITUATION_FLOOR - s.playerSituationRate());
        fit -= 8 * Math.max(0, s.repeatRate() - REPEAT_CEILING);
        fit -= 2 * Math.max(0, s.playerRepeatRate() - 0.05);
        fit -= 5 * Math.max(0, TOP_FLOOR - s.bestShare());
        fit -= 10 * (1 - s.urgentRate());
        fit -= 10 * (1 - s.exactRate());
        fit -= 10 * (1 - s.rate(s.followUpsMatched, s.followUpsAsked));
        s.fitness = fit;
        return fit;
    }

    // ---------------------------------------------------------------- the tuning loop

    static final class Candidate {
        final DialogueSelector.Tuning tuning;
        double fitnessSum;
        int evaluations;
        double last;
        final int born;

        Candidate(DialogueSelector.Tuning tuning, int born) {
            this.tuning = tuning.clamp();
            this.born = born;
        }

        double mean() {
            return evaluations == 0 ? Double.NEGATIVE_INFINITY : fitnessSum / evaluations;
        }
    }

    static DialogueSelector.Tuning mutate(DialogueSelector.Tuning t, Random r, double strength) {
        DialogueSelector.Tuning m = t.copy();
        m.contextChance += (float) (r.nextGaussian() * 0.05 * strength);
        m.specificityBias += (float) (r.nextGaussian() * 0.15 * strength);
        m.temperature *= (float) Math.exp(r.nextGaussian() * 0.2 * strength);
        if (r.nextDouble() < 0.25 * strength) {
            m.window += r.nextBoolean() ? 1 : -1;
        }
        if (r.nextDouble() < 0.25 * strength) {
            m.minOptions += r.nextBoolean() ? 1 : -1;
        }
        m.recentPenalty *= (float) Math.exp(r.nextGaussian() * 0.3 * strength);
        return m.clamp();
    }

    static DialogueSelector.Tuning random(Random r) {
        DialogueSelector.Tuning t = new DialogueSelector.Tuning();
        t.contextChance = 0.4F + r.nextFloat() * 0.5F;
        t.specificityBias = r.nextFloat() * 1.5F;
        t.temperature = 0.5F + r.nextFloat() * 12F;
        t.window = 1 + r.nextInt(7);
        t.minOptions = 1 + r.nextInt(8);
        t.recentPenalty = 0.005F + r.nextFloat() * 0.5F;
        return t.clamp();
    }

    /** The picker as it was before: only lines within a point of the best, picked evenly, recent ones skipped. */
    static DialogueSelector.Tuning oldPicker() {
        DialogueSelector.Tuning t = new DialogueSelector.Tuning();
        t.contextChance = 0.65F;
        t.specificityBias = 0F;
        t.temperature = 1000F;
        t.window = 1;
        t.minOptions = 3;
        t.recentPenalty = 0.005F;
        return t;
    }

    /** lines.txt plus the event lines and scenarios next to it (their ids become valid scenario= values). */
    static DialogueBank loadBank(String path) throws IOException {
        DialogueBank bank;
        InputStream in = new FileInputStream(path);
        try {
            bank = DialogueBank.load(in);
        } finally {
            in.close();
        }
        java.io.File dir = new java.io.File(path).getAbsoluteFile().getParentFile();
        java.io.File events = new java.io.File(dir, "events.txt");
        if (events.exists()) {
            InputStream ev = new FileInputStream(events);
            try {
                bank.read(ev);
            } finally {
                ev.close();
            }
        }
        java.io.File scenarios = new java.io.File(dir, "scenarios.txt");
        if (scenarios.exists()) {
            InputStream sc = new FileInputStream(scenarios);
            try {
                com.pronemod.dialogue.ScenarioBank sb = com.pronemod.dialogue.ScenarioBank.load(sc);
                for (String e : sb.errors) {
                    bank.errors.add("scenarios.txt " + e);
                }
                Set<String> ids = new HashSet<String>();
                for (com.pronemod.dialogue.Scenario x : sb.scenarios) {
                    ids.add(x.id);
                }
                VOCAB.put("scenario", ids);
            } finally {
                sc.close();
            }
        }
        return bank;
    }

    public static void main(String[] args) throws IOException {
        String path = args.length > 0 ? args[0] : "src/main/resources/assets/pronemod/dialogue/lines.txt";
        int generations = args.length > 1 ? Integer.parseInt(args[1]) : 1000;
        String reportPath = args.length > 2 ? args[2] : "tools/sim_report.md";

        DialogueBank bank = loadBank(path);
        DialogueSim sim = new DialogueSim(bank);
        List<String> report = new ArrayList<String>();
        report.add("# Villager dialogue simulation report");
        report.add("");

        // 1. Lint.
        List<String> problems = new ArrayList<String>(bank.errors);
        problems.addAll(lint(bank));
        System.out.println("Lines: " + bank.lines.size() + " (" + sim.replyTotal + " replies, " + sim.playerTotal
                + " player lines)");
        report.add("Lines: " + bank.lines.size() + " (" + sim.replyTotal + " villager replies, " + sim.playerTotal
                + " player lines, " + (bank.lines.size() - sim.replyTotal - sim.playerTotal) + " refusals)");
        report.add("");
        report.add("## Lint");
        report.add("");
        if (problems.isEmpty()) {
            report.add("No problems: every tag is one the game produces, every topic exists.");
        } else {
            for (String p : problems) {
                report.add("- " + p);
            }
        }
        List<String> unreachable = reachability(bank);
        report.add("");
        report.add("## Reachability");
        report.add("");
        if (unreachable.isEmpty()) {
            report.add("Every reply can come up: for each one, a situation built from its own tags puts it in the"
                    + " picker's options for at least one thing you can say.");
        } else {
            for (String p : unreachable) {
                report.add("- " + p);
            }
        }
        problems.addAll(unreachable);
        System.out.println("Lint problems: " + problems.size());
        for (String p : problems) {
            System.out.println("  " + p);
        }

        // 2. Tune.
        Random evo = new Random(20261202L);
        List<Candidate> population = new ArrayList<Candidate>();
        population.add(new Candidate(new DialogueSelector.Tuning(), 0));
        population.add(new Candidate(oldPicker(), 0));
        while (population.size() < 8) {
            population.add(new Candidate(random(evo), 0));
        }
        final int sessions = 40;
        final int perSession = 10;
        List<String> log = new ArrayList<String>();
        List<DialogueSelector.Tuning> finalists = new ArrayList<DialogueSelector.Tuning>();
        long start = System.currentTimeMillis();
        for (int g = 1; g <= generations; g++) {
            long seed = 1000003L * g + 17;
            for (Candidate c : population) {
                Stats s = sim.run(c.tuning, seed, sessions, perSession);
                c.last = sim.fitness(s);
                c.fitnessSum += c.last;
                c.evaluations++;
            }
            // Rank on this generation's conversations (everyone saw the same ones), with a survivor's track
            // record counting for half so one lucky or unlucky draw doesn't decide it.
            Collections.sort(population, new Comparator<Candidate>() {
                public int compare(Candidate a, Candidate b) {
                    return Double.compare(score(b), score(a));
                }

                double score(Candidate c) {
                    return c.evaluations <= 1 ? c.last : 0.5 * c.last + 0.5 * c.mean();
                }
            });
            if (g % 25 == 0) {
                finalists.add(population.get(0).tuning.copy());
            }
            if (g % 50 == 0 || g == 1) {
                Candidate top = population.get(0);
                String line = String.format("gen %4d  leader: this gen %.4f, avg %.4f over %3d gens | %s", g,
                        top.last, top.mean(), top.evaluations, top.tuning);
                System.out.println(line);
                log.add(line);
            }
            // Keep the top 3, refill with mutants of them (and the odd random newcomer).
            double strength = 1.0 - 0.7 * g / (double) generations;
            List<Candidate> next = new ArrayList<Candidate>(population.subList(0, 3));
            while (next.size() < 8) {
                if (evo.nextDouble() < 0.1) {
                    next.add(new Candidate(random(evo), g));
                } else {
                    Candidate parent = next.get(evo.nextInt(3));
                    next.add(new Candidate(mutate(parent.tuning, evo, strength), g));
                }
            }
            population = next;
        }
        long seconds = (System.currentTimeMillis() - start) / 1000;
        for (Candidate c : population) {
            finalists.add(c.tuning.copy());
        }
        finalists.add(new DialogueSelector.Tuning());

        // Final round: every generation's leader (one every 25 generations), the last population and the
        // hand-set defaults all play the same 30,000 fresh exchanges. One generation is only 400 exchanges, so
        // this is what actually picks the winner.
        DialogueSelector.Tuning winnerTuning = null;
        double winnerFit = Double.NEGATIVE_INFINITY;
        List<String> finalRound = new ArrayList<String>();
        for (DialogueSelector.Tuning t : finalists) {
            Stats st = sim.run(t, 4242L, 3000, 10);
            double fit = sim.fitness(st);
            finalRound.add(String.format("%.4f  situation %.0f%%  top tier %.0f%%  choices %.1f  | %s", fit,
                    100 * st.situationRate(), 100 * st.bestShare(), st.effectiveChoices(), t));
            if (fit > winnerFit) {
                winnerFit = fit;
                winnerTuning = t;
            }
        }
        Collections.sort(finalRound, Collections.reverseOrder());
        System.out.println("Winner after " + generations + " generations + final round of " + finalists.size()
                + " (" + seconds + "s loop): " + winnerTuning);

        // 3. Validate.
        Stats now = sim.run(winnerTuning, 99L, 20000, 10);
        Stats before = sim.run(oldPicker(), 99L, 20000, 10);
        sim.fitness(now);
        sim.fitness(before);

        report.add("");
        report.add("## Tuning loop");
        report.add("");
        report.add(generations + " generations, 8 settings each, " + (sessions * perSession)
                + " exchanges per setting per generation (" + (long) generations * 8 * sessions * perSession
                + " exchanges total), " + seconds + "s.");
        report.add("");
        report.add("```");
        report.addAll(log);
        report.add("```");
        report.add("");
        report.add("Final round: the leader every 25 generations, the last population and the old hand-set"
                + " defaults, all on the same 30,000 fresh exchanges. Top 10:");
        report.add("");
        report.add("```");
        report.addAll(finalRound.subList(0, Math.min(10, finalRound.size())));
        report.add("```");
        report.add("");
        report.add("Winner: `" + winnerTuning + "`");
        report.add("");
        report.add("## Validation: 200,000 exchanges (20,000 villagers x 10)");
        report.add("");
        report.add("| | old picker | new picker |");
        report.add("|---|---|---|");
        row(report, "Urgent things answered urgently", before.urgentRate(), now.urgentRate());
        row(report, "Specific remarks answered exactly (when possible)", before.exactRate(), now.exactRate());
        row(report, "Reply mentions your situation (when one could)", before.situationRate(), now.situationRate());
        row(report, "Your line mentions your situation (when one could)", before.playerSituationRate(),
                now.playerSituationRate());
        row(report, "Reply is from the top-scoring tier", before.bestShare(), now.bestShare());
        row(report, "Job-specific reply (when one could)", before.jobLineRate(), now.jobLineRate());
        row(report, "Villager repeats one of its last 8 lines (when it had a fresh one)", before.repeatRate(),
                now.repeatRate());
        report.add(String.format("| Lines realistically in play per reply (effective choices) | %.1f | %.1f |",
                before.effectiveChoices(), now.effectiveChoices()));
        row(report, "You repeat one of your last 8 lines", before.playerRepeatRate(), now.playerRepeatRate());
        row(report, "Villager replies ever said", before.coverage(before.replyCounts, sim.replyTotal),
                now.coverage(now.replyCounts, sim.replyTotal));
        row(report, "Player lines ever said", before.coverage(before.playerCounts, sim.playerTotal),
                now.coverage(now.playerCounts, sim.playerTotal));
        row(report, "Evenness of replies (entropy, 1 = perfectly even)",
                before.entropy(before.replyCounts, sim.replyTotal), now.entropy(now.replyCounts, sim.replyTotal));
        row(report, "Follow-up answered the question you asked", before.rate(before.followUpsMatched,
                before.followUpsAsked), now.rate(now.followUpsMatched, now.followUpsAsked));
        report.add(String.format("| Fitness | %.4f | %.4f |", before.fitness, now.fitness));
        report.add("");
        report.add("## Conversations (new picker)");
        report.add("");
        report.add(String.format("- %d conversations, %.1f exchanges each on average", now.conversations,
                now.conversations == 0 ? 0 : now.conversationLengthSum / (double) now.conversations));
        report.add(String.format("- ended by you saying goodbye: %d; ended by the villager: %d", now.goodbyes,
                now.dismissals));
        report.add(String.format("- exchanges with a furious villager (they just run, no conversation): %d",
                now.furiousEnds));
        report.add(String.format("- stories told: %d; follow-up questions asked: %d", now.storiesOpened,
                now.followUpsAsked));
        report.add(String.format("- presses while a villager was ignoring you: %d", now.ignoredPresses));

        // Most said, and never said.
        report.add("");
        report.add("## Most-said replies (new picker)");
        report.add("");
        Integer[] order = new Integer[bank.lines.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        final int[] counts = now.replyCounts;
        Arrays.sort(order, new Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return counts[b] - counts[a];
            }
        });
        long total = now.exchanges - now.noReply;
        for (int i = 0; i < 10; i++) {
            DialogueLine line = bank.lines.get(order[i]);
            report.add(String.format("- %.2f%%  %s", 100.0 * counts[order[i]] / total, line.text));
        }
        report.add("");
        report.add("## Never said in 200,000 exchanges");
        report.add("");
        int never = 0;
        Map<String, Integer> neverByKind = new TreeMap<String, Integer>();
        for (DialogueLine line : bank.lines) {
            boolean used = line.kind == DialogueLine.Kind.REPLY ? now.replyCounts[line.id] > 0
                    : !line.isPlayerLine() || now.playerCounts[line.id] > 0;
            if (!used) {
                never++;
                report.add("- line " + line.sourceLine + ": " + line.kind.name().toLowerCase() + " | "
                        + line.topics + " | " + line.conditions + " | " + line.text);
            }
        }
        if (never == 0) {
            report.add("Nothing. Every line was said at least once.");
        }
        System.out.println(String.format("Validation: exact %.3f urgent %.3f situation %.3f top %.3f repeat %.4f"
                        + " choices %.2f coverage %.3f entropy %.3f | never said: %d", now.exactRate(),
                now.urgentRate(), now.situationRate(), now.bestShare(), now.repeatRate(), now.effectiveChoices(),
                now.coverage(now.replyCounts, sim.replyTotal), now.entropy(now.replyCounts, sim.replyTotal),
                never));
        System.out.println(String.format("Old picker:  exact %.3f urgent %.3f situation %.3f top %.3f repeat %.4f"
                        + " choices %.2f coverage %.3f entropy %.3f", before.exactRate(), before.urgentRate(),
                before.situationRate(), before.bestShare(), before.repeatRate(), before.effectiveChoices(),
                before.coverage(before.replyCounts, sim.replyTotal),
                before.entropy(before.replyCounts, sim.replyTotal)));

        PrintWriter out = new PrintWriter(new FileWriter(reportPath));
        try {
            for (String line : report) {
                out.println(line);
            }
        } finally {
            out.close();
        }
        System.out.println("Report: " + reportPath);
    }

    static void row(List<String> report, String name, double before, double now) {
        report.add(String.format("| %s | %.1f%% | %.1f%% |", name, 100 * before, 100 * now));
    }

    /**
     * For every reply: for each thing you could say that it answers, set up the situation both lines describe
     * (yours before they answer, theirs after) and check the picker could actually say it.
     */
    static List<String> reachability(DialogueBank bank) {
        List<String> problems = new ArrayList<String>();
        DialogueSelector sel = new DialogueSelector(bank);
        for (DialogueLine reply : bank.lines) {
            if (reply.kind != DialogueLine.Kind.REPLY) {
                continue;
            }
            boolean reachable = false;
            // Lines the villager says on its own (ending a conversation, brushing you off) just need to fit.
            if (isVillagerTopic(bank, reply)) {
                for (String mood : moodsFor(reply)) {
                    Facts f = new Facts();
                    merge(f, reply);
                    f.add("mood", mood);
                    if (f.get("age").isEmpty()) {
                        f.add("age", "adult");
                    }
                    reachable |= DialogueSelector.holds(reply, f, true);
                }
            }
            for (DialogueLine said : bank.lines) {
                if (reachable) {
                    break;
                }
                if (!said.isPlayerLine() || !answers(bank, reply, said)) {
                    continue;
                }
                Facts f = new Facts();
                if (!merge(f, reply) || !merge(f, said)) {
                    continue;
                }
                if (f.get("age").isEmpty()) {
                    f.add("age", "adult");
                }
                if (f.get("job").isEmpty()) {
                    f.add("job", f.has("age", "baby") ? "none" : "farmer");
                }
                if (f.get("held").isEmpty()) {
                    f.add("held", "none");
                }
                Facts mine = f.copy();
                mine.add("mood", said.conditions.containsKey("mood")
                        ? said.conditions.get("mood").iterator().next() : "neutral");
                if (!DialogueSelector.holds(said, mine, false)) {
                    continue;
                }
                Set<String> after = moodsAfter(said);
                for (String mood : moodsFor(reply)) {
                    if (!after.contains(mood)) {
                        continue;
                    }
                    Facts theirs = f.copy();
                    theirs.add("mood", mood);
                    for (Map.Entry<String, String> e : said.sets.entrySet()) {
                        theirs.add(e.getKey(), e.getValue());
                    }
                    for (DialogueSelector.Option o : sel.options(theirs, said, null)) {
                        if (o.line == reply) {
                            reachable = true;
                        }
                    }
                }
            }
            if (!reachable) {
                problems.add("line " + reply.sourceLine + " can never be said (something better always wins): "
                        + reply.text);
            }
        }
        return problems;
    }

    static boolean answers(DialogueBank bank, DialogueLine reply, DialogueLine said) {
        String dir = said.kind == DialogueLine.Kind.GREET ? "greet" : "antagonize";
        boolean open = bank.openTopics.contains(said.topic());
        for (String t : reply.topics) {
            if (t.equals(said.topic()) || t.equals("@" + dir) || t.equals("*") || (open && t.equals("@open"))) {
                return true;
            }
        }
        return false;
    }

    /** Adds a line's conditions (one value each, not mood). False if they clash with what's already there. */
    static boolean merge(Facts f, DialogueLine line) {
        for (Map.Entry<String, Set<String>> c : line.conditions.entrySet()) {
            String key = c.getKey();
            if (key.equals("mood")) {
                continue;
            }
            Set<String> have = f.get(key);
            boolean single = key.equals("job") || key.equals("age") || key.equals("time") || key.equals("held");
            if (single && !have.isEmpty()) {
                boolean ok = false;
                for (String v : c.getValue()) {
                    ok |= have.contains(v);
                }
                if (!ok) {
                    return false;
                }
                continue;
            }
            f.add(key, c.getValue().iterator().next());
        }
        return true;
    }

    /** The moods a villager can be in right after hearing this line (opinion changes as in VillagerChat). */
    static Set<String> moodsAfter(DialogueLine said) {
        Set<String> out = new HashSet<String>();
        int[] deltas = said.kind == DialogueLine.Kind.ANTAGONIZE ? new int[] {-3, -2, -1}
                : said.kind == DialogueLine.Kind.GOODBYE ? new int[] {0}
                : said.topic().equals("apology") ? new int[] {2, 3, 4} : new int[] {0, 1};
        Set<String> need = said.conditions.get("mood");
        for (int score = -10; score <= 10; score++) {
            if (need != null && !need.contains(mood(score))) {
                continue;
            }
            for (int d : deltas) {
                out.add(mood(Math.max(-10, Math.min(10, score + d))));
            }
        }
        return out;
    }

    static List<String> moodsFor(DialogueLine reply) {
        Set<String> m = reply.conditions.get("mood");
        return m == null ? Arrays.asList("friendly", "neutral", "annoyed") : new ArrayList<String>(m);
    }

    static List<String> lint(DialogueBank bank) {
        List<String> problems = new ArrayList<String>();
        Set<String> stories = new HashSet<String>();
        Set<String> asks = new HashSet<String>();
        Set<String> threads = new HashSet<String>();
        for (DialogueLine line : bank.lines) {
            if (line.sets.containsKey("thread")) {
                threads.add(line.sets.get("thread"));
            }
            if (line.sets.containsKey("story")) {
                stories.add(line.sets.get("story"));
            }
            if (line.sets.containsKey("ask")) {
                asks.add(line.sets.get("ask"));
            }
        }
        VOCAB.put("story", stories);
        VOCAB.put("ask", asks);
        VOCAB.put("thread", threads);
        // every overheard conversation someone starts must have somebody to answer it
        for (String thread : threads) {
            boolean answered = false;
            for (DialogueLine line : bank.lines) {
                Set<String> c = line.conditions.get("thread");
                answered |= !line.isPlayerLine() && c != null && c.contains(thread);
            }
            if (!answered) {
                problems.add("thread '" + thread + "' is started but nobody answers it");
            }
        }
        for (String story : stories) {
            boolean asked = false;
            for (DialogueLine line : bank.lines) {
                Set<String> c = line.conditions.get("story");
                asked |= line.isPlayerLine() && c != null && c.contains(story);
            }
            if (!asked) {
                problems.add("story '" + story + "' is told but nobody can ask about it");
            }
        }
        Set<String> topics = new HashSet<String>();
        for (List<String> t : bank.topicsByDir.values()) {
            topics.addAll(t);
        }
        Set<String> answered = new HashSet<String>();
        for (DialogueLine line : bank.lines) {
            for (Map.Entry<String, Set<String>> c : line.conditions.entrySet()) {
                Set<String> known = VOCAB.get(c.getKey());
                if (known == null) {
                    problems.add("line " + line.sourceLine + ": unknown condition key '" + c.getKey() + "'");
                    continue;
                }
                for (String v : c.getValue()) {
                    if (!known.contains(v)) {
                        problems.add("line " + line.sourceLine + ": " + c.getKey() + "=" + v + " is never true");
                    }
                }
            }
            if (line.isPlayerLine() && !topics.contains(line.topic())) {
                problems.add("line " + line.sourceLine + ": topic '" + line.topic() + "' isn't in a topics row");
            }
            if (line.kind == DialogueLine.Kind.REPLY) {
                for (String t : line.topics) {
                    if (!t.startsWith("@") && !t.equals("*") && !topics.contains(t)) {
                        problems.add("line " + line.sourceLine + ": reply topic '" + t + "' doesn't exist");
                    }
                    answered.add(t);
                }
            }
        }
        for (String t : topics) {
            if (!answered.contains(t)) {
                problems.add("topic '" + t + "' has no reply that answers it exactly");
            }
        }
        return problems;
    }
}
