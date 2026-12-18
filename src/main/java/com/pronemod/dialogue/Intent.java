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
 * Per exchange: {@link #afterPlayer}, then {@link #replyFeel} / {@link #bias} while the reply is picked, then
 * {@link #afterReply}.
 */
public final class Intent {
    /** Ticks after the last exchange before everything is forgotten (about two minutes). */
    public static final long FORGET = 2400L;
    /** Exchanges after an apology during which they count as thawing. */
    private static final int THAW_EXCHANGES = 3;

    /** 0..3: how sore they still are. */
    public float grievance;
    /** 0..2: how shaken they are after a threat. */
    public float fear;
    /** 0..2: how pleased they are after a kindness. */
    public float goodwill;
    /** They asked something and the player's next line wasn't an answer to it. */
    public boolean unanswered;
    /** The player just apologised for something (cleared by the next exchange). */
    public boolean apologised;
    /** The tone of the villager's last reply (a TONE_ bit), or 0. */
    private int lastTone;
    public long at = Long.MIN_VALUE / 2;
    /** Exchanges left in which they're still thawing after an apology. */
    private int thaw;
    /** Ordinary chat: grievance and fear ease once this reply is out. */
    private boolean cooling;
    /** How they felt just before the player's latest line (a feel word, or null). */
    private String before;
    /** What the player's latest line was (a did= word), or null. */
    private String did;
    /** The nameable item the player has been holding, and for how many exchanges in a row. */
    private String lastItem;
    private int itemStreak;

    /** How long what's left of a conversation's feelings lasts into the next one (a Minecraft day). */
    public static final long DAY = 24000L;

    // ---- tones as bits, so scoring hundreds of candidate replies doesn't touch strings ----
    private static final int WARM = 1, EARNEST = 2, PLAYFUL = 4, WRY = 8, SLY = 16, GRUFF = 32, PROUD = 64,
            ANXIOUS = 128, WISTFUL = 256, CURT = 512;

    static int toneBits(Set<String> tones) {
        int m = 0;
        for (String t : tones) {
            m |= toneBit(t);
        }
        return m;
    }

    private static int toneBit(String t) {
        switch (t) {
            case "warm": return WARM;
            case "earnest": return EARNEST;
            case "playful": return PLAYFUL;
            case "wry": return WRY;
            case "sly": return SLY;
            case "gruff": return GRUFF;
            case "proud": return PROUD;
            case "anxious": return ANXIOUS;
            case "wistful": return WISTFUL;
            case "curt": return CURT;
            default: return 0;
        }
    }

    private static final Set<String> HOSTILE = Set.of("insult_looks", "insult_smell", "insult_prices",
            "insult_brains", "insult_village", "jab", "mock_voice", "tease_food", "night_taunt", "chase_taunt",
            "chase_shoo", "show_off", "retort");
    private static final Set<String> KIND = Set.of("compliment", "offer_food", "chase_back");

    private static boolean hostile(String topic) {
        return HOSTILE.contains(topic) || topic.startsWith("insult");
    }

    private static boolean rough(String topic) {
        return hostile(topic) || topic.equals("threat");
    }

    // ---- state ----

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
     * The feel= to answer the player's latest line with. A threat from someone they were getting on with (or
     * were already sore with) is answered by how they felt before it; otherwise the threat itself has shaken them
     * and that is what shows.
     */
    public String replyFeel(DialogueLine said) {
        if (said.topic().equals("threat") && ("sore".equals(before) || "warm".equals(before))) {
            return before;
        }
        return feel();
    }

    /** Whether anything at all is pending (nothing to apologise or make excuses for otherwise). */
    public boolean pending() {
        return grievance >= 0.5F || fear >= 0.5F;
    }

    public void copyFrom(Intent o) {
        grievance = o.grievance;
        fear = o.fear;
        goodwill = o.goodwill;
        unanswered = o.unanswered;
        apologised = o.apologised;
        lastTone = o.lastTone;
        at = o.at;
        thaw = o.thaw;
        cooling = o.cooling;
        before = o.before;
        did = o.did;
        lastItem = o.lastItem;
        itemStreak = o.itemStreak;
    }

    public void clear() {
        grievance = 0;
        fear = 0;
        goodwill = 0;
        unanswered = false;
        apologised = false;
        lastTone = 0;
        thaw = 0;
        cooling = false;
        before = null;
        did = null;
        lastItem = null;
        itemStreak = 0;
    }

    /**
     * Starts a new conversation from what was left of the last one: a grudge or a fright saved then, faded by how
     * long ago that was (gone after a day). So someone you threatened this morning is still a bit sore at noon.
     */
    public void resume(float grudge, float fright, long feltAt, long now) {
        clear();
        long gone = now - feltAt;
        if (gone >= 0 && gone < DAY) {
            float k = 0.6F * (1.0F - (float) gone / DAY);
            grievance = Math.min(3, grudge * k);
            fear = Math.min(2, fright * k * 0.5F);
        }
        at = now;
    }

    /** Whether the last exchange was long enough ago that this is a fresh conversation. */
    public boolean stale(long now) {
        return now - at > FORGET;
    }

    /** The item the player is holding this exchange (null for nothing nameable). */
    public void noteItem(String item) {
        itemStreak = item != null && item.equals(lastItem) ? itemStreak + 1 : item != null ? 1 : 0;
        lastItem = item;
    }

    /** What the player just did, for did= tags: their latest line's kind, and kept_item if they're still holding it. */
    public java.util.List<String> did() {
        java.util.List<String> out = new java.util.ArrayList<>(2);
        if (did != null) {
            out.add(did);
        }
        if (itemStreak >= 2) {
            out.add("kept_item");
        }
        return out;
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
        did = t.equals("threat") ? "threat" : hostile(t) ? "rude" : t.equals("excuse") ? "excuse"
                : t.equals("compliment") ? "kind" : t.equals("offer_food") ? "food" : null;
        if (t.equals("threat")) {
            grievance = Math.min(3, grievance + 2);
            fear = Math.min(2, fear + 1.5F);
            goodwill = 0;
        } else if (hostile(t)) {
            grievance = Math.min(3, grievance + 1);
            goodwill = Math.max(0, goodwill - 1);
        } else if (t.equals("apology")) {
            apologised = grievance > 0 || fear > 0;
            if (apologised) {
                thaw = THAW_EXCHANGES;
                did = "apology";
            }
            grievance = Math.max(0, grievance - 2);
            fear = Math.max(0, fear - 2); // "sorry" is what a shaken villager is waiting for
        } else if (t.equals("excuse")) {
            // an excuse isn't an apology: it takes the edge off, but doesn't clear it
            grievance = Math.max(0, grievance - 0.5F);
            fear = Math.max(0, fear - 0.5F);
        } else if (KIND.contains(t)) {
            grievance = Math.max(0, grievance - 1);
            fear = Math.max(0, fear - 0.5F);
            goodwill = Math.min(2, goodwill + 1);
        } else if (!t.equals("goodbye")) {
            cooling = true; // ordinary chat lets things cool, but only after this reply (it still feels them)
        }
        if (wasAsked && rough(t)) {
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
        int tones = reply.toneMask();
        lastTone = reply.tones.isEmpty() ? 0 : toneBit(reply.tones.iterator().next()); // the first listed
        if (reply.text.trim().endsWith("?") && !reply.topics.contains("dismiss")) {
            unanswered = true;
        }
        if ((tones & ANXIOUS) != 0 && fear > 0) {
            fear = Math.min(2, fear + 0.5F); // saying it out loud makes it worse
        }
    }

    // ---- scoring ----

    /**
     * A nudge to a reply's score (-3..+4). Tones are descriptions, so this only leans; a line with no tone is left
     * alone.
     */
    public int bias(DialogueLine reply, DialogueLine said) {
        int tones = reply.toneMask();
        if (tones == 0) {
            return 0;
        }
        int b = 0;
        boolean rough = rough(said.topic());
        if (apologised) {
            if ((tones & (WARM | EARNEST | WISTFUL)) != 0) {
                b += 3;
            } else if ((tones & (GRUFF | CURT)) != 0) {
                b += 1; // a grudging "fine" is a thaw too
            } else if ((tones & (PLAYFUL | PROUD | SLY)) != 0) {
                b -= 2;
            }
        } else if (grievance >= 1 && !rough) {
            // still sore: cool, short, dry
            int step = grievance >= 2 ? 3 : 2;
            if ((tones & (GRUFF | CURT | WRY)) != 0) {
                b += step;
            }
            if ((tones & (WARM | PLAYFUL)) != 0) {
                b -= step;
            }
        }
        if (fear >= 1 && !apologised) {
            if ((tones & ANXIOUS) != 0) {
                b += 2;
            } else if ((tones & CURT) != 0) {
                b += 1;
            } else if ((tones & (PROUD | PLAYFUL | SLY)) != 0) {
                b -= 2;
            }
        }
        if (goodwill >= 1 && grievance < 1 && !hostile(said.topic())) {
            if ((tones & (WARM | PLAYFUL | EARNEST)) != 0) {
                b += 1;
            } else if ((tones & GRUFF) != 0) {
                b -= 1;
            }
        }
        if (unanswered && rough && (tones & (CURT | GRUFF | WRY)) != 0) {
            b += 1; // "I asked you something."
        }
        // no whiplash from the last line's tone
        if (lastTone != 0 && (tones & lastTone) == 0 && (tones & clashes(lastTone)) != 0) {
            b -= 1;
        }
        return Math.max(-3, Math.min(4, b));
    }

    /** Whether this line's tone would jar right after the villager's last line (a cheery beat after a cold reply). */
    public boolean jars(DialogueLine line) {
        int tones = line.toneMask();
        return lastTone != 0 && (tones & lastTone) == 0 && (tones & clashes(lastTone)) != 0;
    }

    /** Tones that jar right after this one. */
    private static int clashes(int last) {
        switch (last) {
            case WARM: return GRUFF | CURT;
            case GRUFF:
            case CURT: return WARM | PLAYFUL;
            case ANXIOUS: return PROUD | PLAYFUL | SLY;
            case PLAYFUL: return ANXIOUS | GRUFF;
            case PROUD: return ANXIOUS;
            default: return 0;
        }
    }

    /**
     * How likely the player's own line is, relative to others, given what's pending: after you've been rude an
     * apology or excuse is likelier (and with nothing to answer for, much less likely), and after a threat you tend
     * to back off rather than push.
     */
    public double playerWeight(DialogueLine line) {
        String t = line.topic();
        boolean sorry = t.equals("apology") || t.equals("excuse");
        double w = 1.0D;
        if (sorry && !pending() && !line.conditions.containsKey("mood") && !line.conditions.containsKey("history")) {
            return 0.2D; // "Sorry about before" with no before; lines written for an annoyed villager still fit
        }
        if (grievance >= 1 && t.equals("apology")) {
            w *= 1.0D + 2.0D * grievance;
        } else if (grievance >= 1 && t.equals("excuse")) {
            w *= 1.0D + 1.5D * grievance;
        } else if (grievance >= 1 && KIND.contains(t)) {
            w *= 1.5D;
        }
        if (fear >= 1 && (t.equals("goodbye") || t.equals("apology"))) {
            w *= 2.5D;
        }
        if (fear >= 1 && rough(t)) {
            w *= 0.5D;
        }
        if (goodwill >= 1 && grievance < 1 && rough(t)) {
            w *= 0.7D;
        }
        return w;
    }

    @Override
    public String toString() {
        String f = feel();
        return "grievance=" + grievance + " fear=" + fear + " goodwill=" + goodwill
                + (unanswered ? " unanswered" : "") + (f != null ? " feel=" + f : "");
    }
}
