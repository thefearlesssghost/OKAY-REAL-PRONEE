package com.pronemod.dialogue;

import java.util.Set;

/**
 * What's still hanging in the air between a villager and a player: a grievance they haven't let go of, fear after a
 * threat, goodwill after a kind gesture, a question they asked and got no answer to, and the tone of their last
 * line. It never decides whether a line can be said, only nudges scores, so the bank's tags stay the rules and
 * this is the direction: a villager you just insulted stays cool through your next hello, thaws if you
 * apologise, and doesn't swing from gruff to chirpy in one breath.
 *
 * Plain Java, no Minecraft types, so tools can run it. One per villager-and-player conversation; fades on its own.
 */
public final class Intent {
    /** Ticks after the last exchange before everything is forgotten (about two minutes). */
    public static final long FORGET = 2400L;

    /** 0..3: how sore they still are. */
    public float grievance;
    /** 0..2: how shaken they are after a threat. */
    public float fear;
    /** 0..2: how pleased they are after a kindness. */
    public float goodwill;
    /** They asked something and the player's next line wasn't an answer to it. */
    public boolean unanswered;
    /**
     * The one word for what's pending, used as the feel= tag: shaken (fear after a threat), sore (a grievance),
     * thawing (just apologised to), warm (a kindness), or null when nothing is.
     */
    public String feel() {
        if (fear >= 1) return "shaken";
        if (grievance >= 1) return "sore";
        if (thaw > 0) return "thawing";
        if (goodwill >= 1) return "warm";
        return null;
    }

    /**
     * The feel= to answer the player's latest line with. A threat out of the blue from someone you were getting
     * on with (or already sore with) is answered by how they felt before it; otherwise the threat itself has
     * shaken them and that is what shows.
     */
    public String replyFeel(DialogueLine said) {
        if (said.topic().equals("threat") && before != null && (before.equals("sore") || before.equals("warm"))) {
            return before;
        }
        return feel();
    }

    /** The player just apologised (cleared by the next exchange). */
    public boolean apologised;
    /** The tone of the villager's last reply, or null. */
    public String lastTone;
    public long at = Long.MIN_VALUE / 2;
    private boolean cooling;
    /** How they felt just before the player's latest line. */
    private String before;
    /** Exchanges left in which they're still thawing after an apology. */
    private int thaw;

    public void copyFrom(Intent o) {
        grievance = o.grievance;
        fear = o.fear;
        goodwill = o.goodwill;
        unanswered = o.unanswered;
        apologised = o.apologised;
        lastTone = o.lastTone;
        at = o.at;
        thaw = o.thaw;
    }

    public void clear() {
        grievance = 0;
        fear = 0;
        goodwill = 0;
        unanswered = false;
        apologised = false;
        lastTone = null;
        thaw = 0;
    }

    private static boolean hostile(String topic) {
        return topic.startsWith("insult") || topic.equals("jab") || topic.equals("mock_voice")
                || topic.equals("tease_food") || topic.equals("night_taunt") || topic.equals("chase_taunt")
                || topic.equals("chase_shoo") || topic.equals("show_off");
    }

    private static boolean kind(String topic) {
        return topic.equals("compliment") || topic.equals("offer_food") || topic.equals("chase_back");
    }

    /** The player said something: update what's pending before the reply is chosen. */
    public void afterPlayer(DialogueLine said, long now) {
        if (now - at > FORGET) {
            clear();
        }
        at = now;
        before = feel();
        String t = said.topic();
        boolean wasAsked = unanswered;
        apologised = false;
        unanswered = false;
        cooling = false;
        if (t.equals("threat")) {
            grievance = Math.min(3, grievance + 2);
            fear = Math.min(2, fear + 1.5F);
            goodwill = 0;
        } else if (hostile(t)) {
            grievance = Math.min(3, grievance + 1);
            goodwill = Math.max(0, goodwill - 1);
        } else if (t.equals("apology")) {
            apologised = grievance > 0;
            if (apologised) {
                thaw = 3;
            }
            grievance = Math.max(0, grievance - 2);
            fear = Math.max(0, fear - 2); // "sorry" is what a shaken villager is waiting for
        } else if (t.equals("excuse")) {
            // an excuse isn't an apology: it takes the edge off, but doesn't clear it
            grievance = Math.max(0, grievance - 0.5F);
            fear = Math.max(0, fear - 0.5F);
        } else if (kind(t)) {
            grievance = Math.max(0, grievance - 1);
            fear = Math.max(0, fear - 0.5F);
            goodwill = Math.min(2, goodwill + 1);
        } else if (t.equals("goodbye")) {
            // leaving doesn't change how they feel
        } else {
            cooling = true; // ordinary chat lets things cool, but only after this reply (it still feels them)
        }
        if (wasAsked && (hostile(t) || t.equals("threat"))) {
            unanswered = true; // they asked something and got an insult back
        }
    }

    /** The villager answered: remember how, and whether they put a question back to the player. */
    public void afterReply(DialogueLine reply) {
        if (thaw > 0) {
            thaw--;
        }
        if (cooling) {
            grievance = Math.max(0, grievance - 0.5F);
            fear = Math.max(0, fear - 0.5F);
            cooling = false;
        }
        lastTone = reply.tones.isEmpty() ? null : reply.tones.iterator().next();
        String text = reply.text.trim();
        boolean asks = text.endsWith("?") && !reply.topics.contains("dismiss");
        if (asks) {
            unanswered = true;
        }
        if (reply.tones.contains("anxious") && fear > 0) {
            fear = Math.min(2, fear + 0.5F);
        }
    }

    private static boolean any(Set<String> tones, String... names) {
        for (String n : names) {
            if (tones.contains(n)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A nudge to a reply's score (about -3..+4). Tones are descriptions, so this only leans; a line with no tone
     * is left alone.
     */
    public int bias(DialogueLine reply, DialogueLine said) {
        Set<String> tones = reply.tones;
        if (tones.isEmpty()) {
            return 0;
        }
        int b = 0;
        String t = said.topic();
        if (apologised) {
            if (any(tones, "warm", "earnest", "wistful")) {
                b += 3;
            } else if (any(tones, "gruff", "curt")) {
                b += 1; // a grudging "fine" is a thaw too
            } else if (any(tones, "playful", "proud", "sly")) {
                b -= 2;
            }
        } else if (grievance >= 1 && !hostile(t) && !t.equals("threat")) {
            // still sore: cool, short, dry
            if (any(tones, "gruff", "curt", "wry")) {
                b += grievance >= 2 ? 3 : 2;
            }
            if (any(tones, "warm", "playful")) {
                b -= grievance >= 2 ? 3 : 2;
            }
        }
        if (fear >= 1 && !apologised) {
            if (any(tones, "anxious")) {
                b += 2;
            } else if (any(tones, "curt")) {
                b += 1;
            } else if (any(tones, "proud", "playful", "sly")) {
                b -= 2;
            }
        }
        if (goodwill >= 1 && grievance < 1 && !hostile(t)) {
            if (any(tones, "warm", "playful", "earnest")) {
                b += 1;
            } else if (any(tones, "gruff")) {
                b -= 1;
            }
        }
        if (unanswered && (hostile(t) || t.equals("threat")) && any(tones, "curt", "gruff", "wry")) {
            b += 1; // "I asked you something."
        }
        // no whiplash from the last line's tone
        if (lastTone != null && !any(tones, lastTone) && clash(lastTone, tones)) {
            b -= 1;
        }
        return Math.max(-3, Math.min(4, b));
    }

    private static boolean clash(String last, Set<String> tones) {
        switch (last) {
            case "warm":
                return any(tones, "gruff", "curt");
            case "gruff":
            case "curt":
                return any(tones, "warm", "playful");
            case "anxious":
                return any(tones, "proud", "playful", "sly");
            case "playful":
                return any(tones, "anxious", "gruff");
            case "proud":
                return any(tones, "anxious");
            default:
                return false;
        }
    }

    /**
     * How likely the player's own line is, relative to others, given what's pending: after you've been rude an
     * apology is likelier, and after a threat you tend to back off rather than push.
     */
    public double playerWeight(DialogueLine line) {
        String t = line.topic();
        double w = 1.0D;
        if (grievance >= 1 && t.equals("apology")) {
            w *= 1.0D + 2.0D * grievance;
        }
        if (grievance >= 1 && t.equals("excuse")) {
            w *= 1.0D + 1.5D * grievance;
        }
        if (grievance >= 1 && kind(t)) {
            w *= 1.5D;
        }
        if (fear >= 1 && (t.equals("goodbye") || t.equals("apology"))) {
            w *= 2.5D;
        }
        if (fear >= 1 && (t.equals("threat") || hostile(t))) {
            w *= 0.5D;
        }
        if (goodwill >= 1 && grievance < 1 && (hostile(t) || t.equals("threat"))) {
            w *= 0.7D;
        }
        return w;
    }

    @Override
    public String toString() {
        return "grievance=" + grievance + " fear=" + fear + " goodwill=" + goodwill
                + (unanswered ? " unanswered" : "") + (lastTone != null ? " last=" + lastTone : "");
    }
}
