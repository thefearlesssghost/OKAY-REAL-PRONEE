package com.pronemod.dialogue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Picks what you say and what the villager says back.
 *
 * What you say: a line for your direction (greet or antagonize) whose conditions hold. If any lines fit your
 * situation (the meat in your hand, the storm, the villager being annoyed with you), one of those is
 * picked most of the time; otherwise a general one.
 *
 * What they say back: every reply whose conditions hold is scored, and one of the best is picked:
 *   +10  answers exactly what you said ("How's it going?" -> "Fine, just bored")
 *    +4  ...if what you said was only an opener ("Hello."), so a remark about your situation can win instead
 *    +2  a general answer for your direction, or a remark that fits any opener
 *    +3  each thing about your situation it mentions (held item, pose, nearby, history); +2 time or weather
 *   +16  instead, for things that can't wait (you're on fire, there's a zombie, they saw you hit someone)
 *    +1  the villager's job
 * So a reply that answers you AND mentions your situation beats one that only answers you, which beats a
 * general one. Anything within a point of the best can be picked. Lines this villager said recently are skipped
 * while there's anything else nearly as good.
 */
public final class DialogueSelector {
    /** How often you bring up your situation when you could (the rest of the time you say something general). */
    public static final float CONTEXT_CHANCE = 0.65F;

    public static final int EXACT = 10;
    public static final int EXACT_OPEN = 4;
    public static final int GROUP = 2;
    public static final int URGENT = 16;

    private final DialogueBank bank;

    public DialogueSelector(DialogueBank bank) {
        this.bank = bank;
    }

    public DialogueBank bank() {
        return bank;
    }

    /** What the player says. dir is "greet" or "antagonize". */
    public DialogueLine pickPlayerLine(Facts facts, String dir, Random rand, Collection<Integer> recent) {
        DialogueLine.Kind kind = "greet".equals(dir) ? DialogueLine.Kind.GREET : DialogueLine.Kind.ANTAGONIZE;
        List<DialogueLine> general = new ArrayList<DialogueLine>();
        List<DialogueLine> situational = new ArrayList<DialogueLine>();
        for (DialogueLine line : bank.lines) {
            if (line.kind == kind && holds(line, facts, false)) {
                (line.conditions.isEmpty() ? general : situational).add(line);
            }
        }
        List<DialogueLine> pool = !situational.isEmpty() && (general.isEmpty() || rand.nextFloat() < CONTEXT_CHANCE)
                ? situational : general;
        return pick(pool, rand, recent);
    }

    /** The villager's answer to what the player said, or null if nothing fits. */
    public DialogueLine pickReply(Facts facts, DialogueLine said, Random rand, Collection<Integer> recent) {
        return pick(topReplies(facts, said, recent), rand, recent);
    }

    /**
     * The replies one could be picked from: the best, give or take a point (so a job's +1 doesn't drown out
     * everything else). If that leaves fewer than MIN_OPTIONS, or this villager said all of them lately,
     * it widens to anything nearly as good, so you don't hear one line every single time.
     */
    public List<DialogueLine> topReplies(Facts facts, DialogueLine said, Collection<Integer> recent) {
        List<DialogueLine> candidates = new ArrayList<DialogueLine>();
        List<Integer> scores = new ArrayList<Integer>();
        int bestScore = Integer.MIN_VALUE;
        for (DialogueLine line : bank.lines) {
            if (line.kind != DialogueLine.Kind.REPLY) {
                continue;
            }
            int score = score(line, facts, said);
            if (score >= 0) {
                candidates.add(line);
                scores.add(score);
                bestScore = Math.max(bestScore, score);
            }
        }
        List<DialogueLine> tier = new ArrayList<DialogueLine>();
        for (int slack : TIERS) {
            tier = new ArrayList<DialogueLine>();
            for (int i = 0; i < candidates.size(); i++) {
                if (scores.get(i) >= bestScore - slack) {
                    tier.add(candidates.get(i));
                }
            }
            if (tier.size() >= MIN_OPTIONS && (recent == null || !allRecent(tier, recent))) {
                break;
            }
        }
        return tier;
    }

    /** How far below the best score a reply may be: normally, then when the best are too few or all said lately. */
    private static final int[] TIERS = {1, 3};
    public static final int MIN_OPTIONS = 3;

    private static boolean allRecent(List<DialogueLine> lines, Collection<Integer> recent) {
        for (DialogueLine line : lines) {
            if (!recent.contains(line.id)) {
                return false;
            }
        }
        return true;
    }

    /** What an annoyed villager says instead of opening its shop. */
    public DialogueLine pickRefusal(Facts facts, Random rand, Collection<Integer> recent) {
        List<DialogueLine> pool = new ArrayList<DialogueLine>();
        for (DialogueLine line : bank.lines) {
            if (line.kind == DialogueLine.Kind.REFUSE && holds(line, facts, true)) {
                pool.add(line);
            }
        }
        return pick(pool, rand, recent);
    }

    /** A reply's score for this conversation, or -1 if it can't be used. */
    public int score(DialogueLine reply, Facts facts, DialogueLine said) {
        if (!holds(reply, facts, true)) {
            return -1;
        }
        String topic = said.topic();
        String dir = said.kind == DialogueLine.Kind.GREET ? "greet" : "antagonize";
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
            } else if (key.equals("held") || key.equals("state") || key.equals("near") || key.equals("history")) {
                score += 3;
            } else if (key.equals("time") || key.equals("weather")) {
                score += 2;
            } else if (key.equals("job")) {
                score += 1;
            }
        }
        return score;
    }

    public static boolean isUrgent(String key, Set<String> values) {
        return (key.equals("state") && values.contains("burning"))
                || (key.equals("near") && values.contains("zombie"))
                || (key.equals("history") && values.contains("witnessed"));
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

    private static DialogueLine pick(List<DialogueLine> pool, Random rand, Collection<Integer> recent) {
        if (pool.isEmpty()) {
            return null;
        }
        if (recent != null && !recent.isEmpty()) {
            List<DialogueLine> fresh = new ArrayList<DialogueLine>();
            for (DialogueLine line : pool) {
                if (!recent.contains(line.id)) {
                    fresh.add(line);
                }
            }
            if (!fresh.isEmpty()) {
                pool = fresh;
            }
        }
        return pool.get(rand.nextInt(pool.size()));
    }
}
