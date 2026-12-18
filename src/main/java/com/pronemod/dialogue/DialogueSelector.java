package com.pronemod.dialogue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Picks what you say and what the villager says back.
 *
 * What you say: a line for your direction (greet or antagonize) whose conditions hold. If any lines fit your
 * situation (the meat in your hand, the storm, the villager being annoyed with you), one of those is picked most
 * of the time (Tuning.contextChance); otherwise a general one. Lines for the villager's job or age count as
 * general ones for that villager. More specific lines get a small extra weight.
 *
 * What they say back: every reply whose conditions hold is scored:
 *   +10  answers exactly what you said ("How's it going?" -> "Fine, just bored")
 *    +4  ...if what you said was only an opener ("Hello."), so a remark about your situation can win instead
 *    +2  a general answer for your direction, or a remark that fits any opener
 *    +3  each thing about your situation it mentions (held item, pose, nearby, history); +2 time or weather
 *   +16  instead, for things that can't wait (you're on fire, there's a zombie, they saw you hit someone)
 *    +1  the villager's job
 *
 * Then two hard rules keep it consistent:
 *   1. If anything can't wait, only those lines are used.
 *   2. If you said something specific (not just an opener) and some reply answers it exactly, only exact
 *      answers are used. A general "Rude!" never beats a real comeback to "You smell like a compost bin."
 *
 * Within that, it's a weighted draw rather than "always the top line": a reply within Tuning.window points of
 * the best gets weight e^((score - best) / temperature), so better-fitting lines come up more often but the
 * rest still get their turn. Lines this villager said recently are weighted down hard (Tuning.recentPenalty).
 * The defaults came out of tools/DialogueSim.java (1000 generations of tuning); see that file.
 */
public final class DialogueSelector {

    /** The knobs the simulator tunes. Defaults are the tuned values. */
    public static final class Tuning {
        /** How often you bring up your situation when you could. */
        public float contextChance = 0.78F;
        /** Extra weight per condition on your own lines (more specific lines come up a bit more). */
        public float specificityBias = 0.59F;
        /** Score points per step of weight falloff. Higher = flatter, more variety. */
        public float temperature = 2.24F;
        /** Replies more than this many points below the best are never used. Capped at 7 (see clamp). */
        public int window = 6;
        /** If fewer replies than this are in the window, it opens up 2 more points (still within the rules). */
        public int minOptions = 3;
        /** Weight multiplier for a line this villager said recently. */
        public float recentPenalty = 0.026F;

        public Tuning copy() {
            Tuning t = new Tuning();
            t.contextChance = contextChance;
            t.specificityBias = specificityBias;
            t.temperature = temperature;
            t.window = window;
            t.minOptions = minOptions;
            t.recentPenalty = recentPenalty;
            return t;
        }

        /** Keeps every knob in a range where the hard rules and the job/situation bonuses still mean something. */
        public Tuning clamp() {
            contextChance = Math.max(0.3F, Math.min(0.95F, contextChance));
            specificityBias = Math.max(0F, Math.min(2F, specificityBias));
            temperature = Math.max(0.5F, Math.min(20F, temperature));
            window = Math.max(1, Math.min(7, window));
            minOptions = Math.max(1, Math.min(8, minOptions));
            recentPenalty = Math.max(0.005F, Math.min(1F, recentPenalty));
            return this;
        }

        @Override
        public String toString() {
            return String.format("contextChance=%.2f specificityBias=%.2f temperature=%.2f window=%d minOptions=%d"
                    + " recentPenalty=%.3f", contextChance, specificityBias, temperature, window, minOptions,
                    recentPenalty);
        }
    }

    /** A reply that could be said, and how likely it is. */
    public static final class Option {
        public final DialogueLine line;
        public final int score;
        public final double weight;

        Option(DialogueLine line, int score, double weight) {
            this.line = line;
            this.score = score;
            this.weight = weight;
        }
    }

    /** How often, talking to a group, you speak to the whole group when there's a line for what you're doing. */
    public static final float GROUP_ADDRESS = 0.88F;
    public static final int EXACT = 10;
    public static final int EXACT_OPEN = 4;
    public static final int GROUP = 2;
    public static final int URGENT = 16;

    private final DialogueBank bank;
    public Tuning tuning;
    /** Replies that could answer a topic at all, so each pick doesn't scan the whole bank. */
    private final Map<String, List<DialogueLine>> replyIndex = new HashMap<String, List<DialogueLine>>();
    private final Map<DialogueLine.Kind, List<DialogueLine>> kindIndex = new HashMap<DialogueLine.Kind, List<DialogueLine>>();

    public DialogueSelector(DialogueBank bank) {
        this(bank, new Tuning());
    }

    public DialogueSelector(DialogueBank bank, Tuning tuning) {
        this.bank = bank;
        this.tuning = tuning;
        for (DialogueLine.Kind k : DialogueLine.Kind.values()) {
            kindIndex.put(k, new ArrayList<DialogueLine>());
        }
        for (DialogueLine line : bank.lines) {
            kindIndex.get(line.kind).add(line);
        }
    }

    private List<DialogueLine> repliesFor(DialogueLine said) {
        String topic = said.topic();
        String dir = said.direction();
        String key = dir + "|" + topic;
        List<DialogueLine> list = replyIndex.get(key);
        if (list == null) {
            boolean open = bank.openTopics.contains(topic);
            list = new ArrayList<DialogueLine>();
            for (DialogueLine line : kindIndex.get(DialogueLine.Kind.REPLY)) {
                for (String t : line.topics) {
                    if (t.equals(topic) || t.equals("@" + dir) || t.equals("*") || (open && t.equals("@open"))) {
                        list.add(line);
                        break;
                    }
                }
            }
            replyIndex.put(key, list);
        }
        return list;
    }

    public DialogueBank bank() {
        return bank;
    }

    /** What the player says. dir is "greet" or "antagonize". */
    public DialogueLine pickPlayerLine(Facts facts, String dir, Random rand, Collection<Integer> recent) {
        return pickPlayerLine(facts, dir, rand, recent, null);
    }

    /** What you say, leaning on what's pending (an apology is likelier after you were rude). */
    public DialogueLine pickPlayerLine(Facts facts, String dir, Random rand, Collection<Integer> recent,
                                       String onlyTopic, Intent intent) {
        if (onlyTopic != null) {
            DialogueLine only = pickPlayerLine(facts, dir, rand, recent, onlyTopic, true, intent);
            if (only != null) {
                return only;
            }
        }
        return pickPlayerLine(facts, dir, rand, recent, null, false, intent);
    }

    /** As above, but only lines about one topic if there are any (Interrupt, to a group). */
    public DialogueLine pickPlayerLine(Facts facts, String dir, Random rand, Collection<Integer> recent,
                                       String onlyTopic) {
        return pickPlayerLine(facts, dir, rand, recent, onlyTopic, (Intent) null);
    }

    private DialogueLine pickPlayerLine(Facts facts, String dir, Random rand, Collection<Integer> recent,
                                        String onlyTopic, boolean restrict, Intent pending) {
        DialogueLine.Kind kind = "greet".equals(dir) ? DialogueLine.Kind.GREET
                : "goodbye".equals(dir) ? DialogueLine.Kind.GOODBYE : DialogueLine.Kind.ANTAGONIZE;
        List<DialogueLine> general = new ArrayList<DialogueLine>();
        List<DialogueLine> situational = new ArrayList<DialogueLine>();
        List<DialogueLine> followUps = new ArrayList<DialogueLine>();
        for (DialogueLine line : kindIndex.get(kind)) {
            if (restrict && !line.topic().equals(onlyTopic)) {
                continue;
            }
            if (holds(line, facts, false)) {
                if (line.conditions.containsKey("story")) {
                    followUps.add(line);
                } else {
                    (isSituational(line) ? situational : general).add(line);
                }
            }
        }
        // They just told you a story: you ask about it.
        if (!followUps.isEmpty()) {
            general = followUps;
            situational = new ArrayList<DialogueLine>();
        }
        // Talking to a group, you mostly address the group ("Hello, everyone!") where there's a line for it.
        if (followUps.isEmpty() && !facts.get("group").isEmpty()) {
            List<DialogueLine> toGroup = new ArrayList<DialogueLine>();
            for (DialogueLine line : situational) {
                if (line.conditions.containsKey("group")) {
                    toGroup.add(line);
                }
            }
            for (DialogueLine line : general) {
                if (line.conditions.containsKey("group")) {
                    toGroup.add(line);
                }
            }
            if (!toGroup.isEmpty() && rand.nextFloat() < GROUP_ADDRESS && !allRecent(toGroup, recent)) {
                general = toGroup;
                situational = new ArrayList<DialogueLine>();
            }
        }
        // Mid-chase, what you say is mostly about the chase.
        List<DialogueLine> chase = new ArrayList<DialogueLine>();
        for (DialogueLine line : situational) {
            if (line.conditions.containsKey("chase")) {
                chase.add(line);
            }
        }
        if (!chase.isEmpty() && rand.nextFloat() < 0.7F && !allRecent(chase, recent)) {
            situational = chase;
            general = new ArrayList<DialogueLine>();
        }
        boolean useSituation = !situational.isEmpty()
                && (general.isEmpty() || (rand.nextFloat() < tuning.contextChance && !allRecent(situational, recent)));
        List<DialogueLine> pool = useSituation ? situational : general;
        if (pool.isEmpty()) {
            return null;
        }
        double[] weights = new double[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            DialogueLine line = pool.get(i);
            double w = 1 + tuning.specificityBias * Math.max(0, line.conditions.size() - 1);
            if (pending != null) {
                w *= pending.playerWeight(line);
            }
            if (recent != null && recent.contains(line.id)) {
                w *= tuning.recentPenalty;
            }
            weights[i] = w;
        }
        return pool.get(draw(weights, rand));
    }

    /**
     * Whether one of your lines is about your situation. Lines that only depend on who you're talking to (their
     * job, or that they're a kid) are ordinary lines for that villager, so they don't crowd out the rest.
     */
    public static boolean isSituational(DialogueLine line) {
        for (String key : line.conditions.keySet()) {
            if (!key.equals("job") && !key.equals("age") && !key.equals("personality") && !key.equals("humor") && !key.equals("dealer")) {
                return true;
            }
        }
        return false;
    }

    /** The villager's answer to what the player said, or null if nothing fits. */
    public DialogueLine pickReply(Facts facts, DialogueLine said, Random rand, Collection<Integer> recent) {
        return pickReply(facts, said, rand, recent, null);
    }

    /** As above, leaning on what's still pending between them (see {@link Intent}); null for none. */
    public DialogueLine pickReply(Facts facts, DialogueLine said, Random rand, Collection<Integer> recent, Intent intent) {
        List<Option> options = options(facts, said, recent, intent);
        if (options.isEmpty()) {
            return null;
        }
        double[] weights = new double[options.size()];
        for (int i = 0; i < weights.length; i++) {
            weights[i] = options.get(i).weight;
        }
        return options.get(draw(weights, rand)).line;
    }

    /** Every reply that could be said back, with its weight (they don't need to add up to 1). */
    public List<Option> options(Facts facts, DialogueLine said, Collection<Integer> recent) {
        return options(facts, said, recent, null);
    }

    public List<Option> options(Facts facts, DialogueLine said, Collection<Integer> recent, Intent intent) {
        List<DialogueLine> candidates = new ArrayList<DialogueLine>();
        List<Integer> scores = new ArrayList<Integer>();
        boolean open = bank.openTopics.contains(said.topic());
        boolean anyUrgent = false;
        boolean anyExact = false;
        for (DialogueLine line : repliesFor(said)) {
            int score = score(line, facts, said);
            if (score < 0) {
                continue;
            }
            if (intent != null && !isUrgentLine(line)) {
                score = Math.max(0, score + intent.bias(line, said));
            }
            candidates.add(line);
            scores.add(score);
            anyUrgent |= isUrgentLine(line);
            anyExact |= line.topics.contains(said.topic());
        }

        // The hard rules. (The Shady Villager's own lines count as exact answers: he steers every chat to his deals.)
        boolean shady = facts.has("job", "shady");
        List<DialogueLine> kept = new ArrayList<DialogueLine>();
        List<Integer> keptScores = new ArrayList<Integer>();
        for (int i = 0; i < candidates.size(); i++) {
            DialogueLine line = candidates.get(i);
            if (anyUrgent && !isUrgentLine(line)) {
                continue;
            }
            if (!anyUrgent && !open && anyExact && !line.topics.contains(said.topic())
                    && !(shady && isShadyLine(line))) {
                continue;
            }
            kept.add(line);
            keptScores.add(scores.get(i));
        }

        if (shady) {
            // Strong bias: his own lines take most of the weight, the basic replies the rest.
            List<DialogueLine> own = new ArrayList<DialogueLine>();
            List<Integer> ownScores = new ArrayList<Integer>();
            List<DialogueLine> basic = new ArrayList<DialogueLine>();
            List<Integer> basicScores = new ArrayList<Integer>();
            for (int i = 0; i < kept.size(); i++) {
                if (isShadyLine(kept.get(i))) {
                    own.add(kept.get(i));
                    ownScores.add(keptScores.get(i));
                } else {
                    basic.add(kept.get(i));
                    basicScores.add(keptScores.get(i));
                }
            }
            if (!own.isEmpty() && !basic.isEmpty()) {
                List<Option> mine = windowed(own, ownScores, recent);
                List<Option> rest = windowed(basic, basicScores, recent);
                List<Option> out = new ArrayList<Option>();
                scaleInto(out, mine, SHADY_OWN_SHARE);
                scaleInto(out, rest, 1.0D - SHADY_OWN_SHARE);
                return out;
            }
        }
        return windowed(kept, keptScores, recent);
    }

    /** Share of a Shady Villager's replies that come from his own lines, when he has any that fit. */
    public static final double SHADY_OWN_SHARE = 0.85D;

    public static boolean isShadyLine(DialogueLine line) {
        Set<String> jobs = line.conditions.get("job");
        return jobs != null && jobs.contains("shady");
    }

    private static void scaleInto(List<Option> out, List<Option> options, double share) {
        double total = 0;
        for (Option o : options) {
            total += o.weight;
        }
        if (total <= 0) {
            return;
        }
        for (Option o : options) {
            out.add(new Option(o.line, o.score, o.weight / total * share));
        }
    }

    /** The window and the weights: replies near the best score, better ones likelier, recent ones much less so. */
    private List<Option> windowed(List<DialogueLine> kept, List<Integer> keptScores, Collection<Integer> recent) {
        int best = Integer.MIN_VALUE;
        for (int score : keptScores) {
            best = Math.max(best, score);
        }
        int window = tuning.window;
        int inWindow = countWithin(keptScores, best, window);
        if (inWindow < tuning.minOptions) {
            window = Math.min(window + 2, 7);
        }

        List<Option> options = new ArrayList<Option>();
        for (int i = 0; i < kept.size(); i++) {
            int score = keptScores.get(i);
            if (score < best - window) {
                continue;
            }
            double w = Math.exp((score - best) / (double) tuning.temperature);
            if (recent != null && recent.contains(kept.get(i).id)) {
                w *= tuning.recentPenalty;
            }
            options.add(new Option(kept.get(i), score, w));
        }
        return options;
    }

    /** True if you've said every one of these lately (then you talk about something else instead). */
    private static boolean allRecent(List<DialogueLine> lines, Collection<Integer> recent) {
        if (recent == null) {
            return false;
        }
        for (DialogueLine line : lines) {
            if (!recent.contains(line.id)) {
                return false;
            }
        }
        return true;
    }

    private static int countWithin(List<Integer> scores, int best, int window) {
        int n = 0;
        for (int s : scores) {
            if (s >= best - window) {
                n++;
            }
        }
        return n;
    }

    /**
     * A villager line for a topic that isn't an answer to anything you said: "dismiss" when they end the
     * conversation, "ignoring" when you keep talking after. Lines about this villager or the moment come up more.
     */
    public DialogueLine pickTopic(Facts facts, String topic, Random rand, Collection<Integer> recent) {
        List<DialogueLine> pool = new ArrayList<DialogueLine>();
        for (DialogueLine line : kindIndex.get(DialogueLine.Kind.REPLY)) {
            if (line.topics.contains(topic) && holds(line, facts, true)) {
                pool.add(line);
            }
        }
        if (pool.isEmpty()) {
            return null;
        }
        int best = Integer.MIN_VALUE;
        for (DialogueLine line : pool) {
            best = Math.max(best, situationScore(line));
        }
        double[] weights = new double[pool.size()];
        for (int i = 0; i < weights.length; i++) {
            DialogueLine line = pool.get(i);
            double w = Math.exp((situationScore(line) - best) / (double) tuning.temperature);
            if (recent != null && recent.contains(line.id)) {
                w *= tuning.recentPenalty;
            }
            weights[i] = w;
        }
        return pool.get(draw(weights, rand));
    }

    /** What an annoyed villager says instead of opening its shop. Job-specific ones come up a bit more. */
    public DialogueLine pickRefusal(Facts facts, Random rand, Collection<Integer> recent) {
        List<DialogueLine> pool = new ArrayList<DialogueLine>();
        for (DialogueLine line : kindIndex.get(DialogueLine.Kind.REFUSE)) {
            if (holds(line, facts, true)) {
                pool.add(line);
            }
        }
        if (pool.isEmpty()) {
            return null;
        }
        double[] weights = new double[pool.size()];
        for (int i = 0; i < weights.length; i++) {
            DialogueLine line = pool.get(i);
            double w = line.conditions.containsKey("job") ? 3 : 1;
            if (recent != null && recent.contains(line.id)) {
                w *= tuning.recentPenalty;
            }
            weights[i] = w;
        }
        return pool.get(draw(weights, rand));
    }

    /** A reply's score for this conversation, or -1 if it can't be used. */
    public int score(DialogueLine reply, Facts facts, DialogueLine said) {
        if (!holds(reply, facts, true)) {
            return -1;
        }
        String topic = said.topic();
        String dir = said.direction();
        boolean open = bank.openTopics.contains(topic);
        int answer = -1;
        for (String t : reply.topics) {
            if (t.equals(topic)) {
                answer = Math.max(answer, open ? EXACT_OPEN : EXACT);
            } else if (t.equals("@" + dir) || (open && t.equals("@open"))) {
                answer = Math.max(answer, GROUP);
            } else if (t.equals("*")) {
                answer = Math.max(answer, 0);
            }
        }
        if (answer < 0) {
            return -1;
        }
        return answer + situationScore(reply);
    }

    /** How much of the conversation's situation a line refers to. */
    public static int situationScore(DialogueLine line) {
        int score = 0;
        for (Map.Entry<String, Set<String>> c : line.conditions.entrySet()) {
            String key = c.getKey();
            if (isUrgent(key, c.getValue())) {
                score += URGENT;
            } else if (key.equals("held") && c.getValue().contains("dragon_egg")) {
                score += 9; // the one item in the game nobody can ignore: it outranks any ordinary remark
            } else if (key.equals("held") || key.equals("state") || key.equals("near") || key.equals("history")) {
                score += 3;
            } else if (key.equals("time") || key.equals("weather")) {
                score += 2;
            } else if (key.equals("scenario")) {
                score += 6; // a line written for this very scenario beats the category's general ones
            } else if (key.equals("past") || key.equals("outcome")) {
                score += 3;
            } else if (key.equals("biome") || key.equals("choice") || key.equals("event")) {
                score += 1;
            } else if (key.equals("story") || key.equals("ask") || key.equals("callback")) {
                score += 3;
            } else if (key.equals("awkward") || key.equals("dealer") || key.equals("chase")
                    || key.equals("group") || key.equals("cause")) {
                score += 3;
            } else if (key.equals("gossip") || key.equals("did") || key.equals("asked")) {
                score += 3; // news about you, or what you just did: more to the point than a general line
            } else if (key.equals("route")) {
                score += 3; // what they're in the middle of
            } else if (key.equals("feel")) {
                score += 3; // answers what's still hanging between you, so it beats a generic answer
            } else if (key.equals("personality") || key.equals("humor") || key.equals("lean") || key.equals("last")) {
                score += 2;
            } else if (key.equals("job")) {
                score += 1;
            }
        }
        return score;
    }

    public static boolean isUrgentLine(DialogueLine line) {
        for (Map.Entry<String, Set<String>> c : line.conditions.entrySet()) {
            if (isUrgent(c.getKey(), c.getValue())) {
                return true;
            }
        }
        return false;
    }

    public static boolean isUrgent(String key, Set<String> values) {
        return (key.equals("state") && values.contains("burning"))
                || (key.equals("near") && values.contains("zombie"))
                || (key.equals("history") && values.contains("witnessed"))
                // the 6th greeting in a row: they always react to how weird this is getting
                || (key.equals("awkward") && values.contains("very"));
    }

    /**
     * Whether every condition holds. Villager lines have two defaults: grown-ups only unless the line says
     * age=baby, and never furious unless the line says so (a furious villager only ever runs).
     */
    public static boolean holds(DialogueLine line, Facts facts, boolean villagerLine) {
        for (Map.Entry<String, Set<String>> c : line.conditions.entrySet()) {
            boolean any = false;
            for (String v : c.getValue()) {
                if (facts.has(c.getKey(), v)) {
                    any = true;
                    break;
                }
            }
            if (!any) {
                return false;
            }
        }
        if (villagerLine) {
            if (!line.conditions.containsKey("age") && facts.has("age", "baby")) {
                return false;
            }
            if (!line.conditions.containsKey("mood") && facts.has("mood", "furious")) {
                return false;
            }
        }
        return true;
    }

    private static int draw(double[] weights, Random rand) {
        double total = 0;
        for (double w : weights) {
            total += w;
        }
        double r = rand.nextDouble() * total;
        for (int i = 0; i < weights.length; i++) {
            r -= weights[i];
            if (r < 0) {
                return i;
            }
        }
        return weights.length - 1;
    }
}
