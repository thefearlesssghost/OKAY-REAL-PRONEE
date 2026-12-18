package com.pronemod.dialogue;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Whether a villager's line puts a question to the player, and what kind, so the player's next line can answer it
 * (the asked= tag; topic "answer"):
 * <ul>
 *   <li>how_you: "And you?" after telling you how they are</li>
 *   <li>offer: they propose something: to sell you something, show you, play, come along ("Wanna play tag?")</li>
 *   <li>agree: a question that only wants you to agree ("Lovely day, isn't it?")</li>
 *   <li>request: they want something from you ("Could you help me out?")</li>
 *   <li>open: a real what/how/why question</li>
 *   <li>yesno: a real yes-or-no question</li>
 *   <li>rhetorical: not really a question ("Is this how you greet people?"), usually after you were rude</li>
 * </ul>
 * Worked out from the text; a line can say for itself with sets=asked:KIND (or sets=asked:none).
 * Lines villagers say among themselves, and random-event lines (which have their own flow), never ask.
 */
public final class Questions {
    public static final Set<String> KINDS = Set.of("how_you", "offer", "agree", "request", "open", "yesno", "rhetorical");

    private static final Set<String> AMONG_THEMSELVES = Set.of("overheard", "overheard_you", "overheard_reply",
            "overheard_end", "hangout", "hangout_reply", "duet", "duet_reply", "duet_end", "gossip_tell",
            "gossip_reply", "chime", "backup", "g_interrupt", "g_bye", "g_dismiss", "straight", "aside", "dismiss",
            "ignoring");
    private static final Set<String> ROUGH = Set.of("threat", "jab", "mock_voice", "tease_food", "night_taunt",
            "show_off", "chase_taunt", "chase_shoo", "interrupt", "insult_looks", "insult_smell", "insult_prices",
            "insult_brains", "insult_village", "retort");

    private static final Pattern HOW_YOU = Pattern.compile("^(and )?(you|yourself)\\?$|^(and )?how about you\\?$"
            + "|^(and )?what about you\\?$|^how are you( doing)?\\??$|^and how are you\\??$|^how('s| is) your day\\?$");
    private static final Pattern OFFER = Pattern.compile("\\b(interested|wanna|want (one|some|it|a|to)|buy(ing)?\\b"
            + "|trade\\b|what'll it be|care (for|to)|fancy (one|some|a)|take a look|like (one|some|a|to)\\b|can i (come|stay"
            + "|tag)|mind if i|shall we|deal\\?|are we sharing|is that for sharing)");
    private static final Pattern REQUEST = Pattern.compile("^(could|can|would|will) you\\b.*\\b(help|give|bring|lend"
            + "|spare|find|fetch|keep|watch|carry|take|stick|put)\\b|\\bhelp me\\b|\\bspare\\b|^can i have"
            + "|please\\?$|, will you\\?$|, would you\\?$");
    private static final Pattern AGREE = Pattern.compile("(,| ) ?(isn't it|aren't you|aren't we|don't we( all)?|wouldn't you"
            + "|don't you think|right|okay|did you notice|you know that|doesn't it|isn't that|haven't you|is it)\\?$");
    private static final Pattern WH = Pattern.compile("^(what|how|where|why|who|when|which|whose)\\b|^anything "
            + "(else|new|on|weighing|i can)|^any (news|work)|^so,? what");
    private static final Pattern RHETORIC = Pattern.compile("^(do you (ever|even|always|really)|is (this|that) "
            + "(how|what|supposed|really|a)|who (does|says|asked|raised|taught)|what (is|was) (wrong|happening|that"
            + " supposed)|are you (serious|kidding|done|finished|always|even)|really\\?$|seriously\\?$|is it\\?$|"
            + "was (that|it) (supposed|necessary|really)|did you (really|just)|why would|how dare|can't you|"
            + "don't you|isn't (it|that) (obvious|enough)|what did you expect|happy now|satisfied)");

    private Questions() {
    }

    /** The kind of question this line puts to the player, or null if it doesn't ask anything. */
    public static String kind(DialogueLine line) {
        String set = line.sets.get("asked");
        if (set != null) {
            return set.equals("none") ? null : set;
        }
        String text = line.text.trim();
        if (!text.endsWith("?")) {
            return null;
        }
        for (String t : line.topics) {
            if (AMONG_THEMSELVES.contains(t) || t.startsWith("ev_") || t.startsWith("g_")) {
                return null;
            }
        }
        String last = lastSentence(text).toLowerCase(Locale.ROOT);
        // only a reply to rudeness (not a held-item remark that's also a hello)
        boolean rough = true;
        for (String t : line.topics) {
            rough &= ROUGH.contains(t) || t.equals("@antagonize");
        }
        boolean cold = (line.toneMask() & (Intent.toneBits(Set.of("wry", "curt", "gruff", "sly")))) != 0;
        if (HOW_YOU.matcher(last).find() && !rough) {
            return "how_you";
        }
        if (RHETORIC.matcher(last).find() || rough || last.contains("this is my thanks") || caps(text)) {
            return "rhetorical";
        }
        if (REQUEST.matcher(last).find()) {
            return "request";
        }
        if (OFFER.matcher(last).find()) {
            return "offer";
        }
        if (AGREE.matcher(last).find()) {
            return cold ? "rhetorical" : "agree";
        }
        if (WH.matcher(last).find()) {
            return "open";
        }
        return "yesno";
    }

    /** Null if a line's sets=asked: names a real kind, else what's wrong. */
    public static String check(DialogueLine line) {
        String set = line.sets.get("asked");
        return set == null || set.equals("none") || KINDS.contains(set) ? null : "sets=asked:" + set + " isn't a kind";
    }

    /** The last sentence, without leading dots, dashes or quotes. */
    static String lastSentence(String text) {
        String s = text;
        int cut = -1;
        for (int i = s.length() - 2; i > 0; i--) {
            char c = s.charAt(i);
            if ((c == '.' || c == '!' || c == '?') && Character.isWhitespace(s.charAt(i + 1))) {
                cut = i + 1;
                break;
            }
        }
        if (cut > 0) {
            s = s.substring(cut);
        }
        return s.replaceAll("^[\\s.…\"'*-]+", "");
    }

    /** A shouted word or two ("THIS is my reward?") makes it rhetorical. */
    private static boolean caps(String text) {
        int run = 0;
        for (String w : text.split("\\s+")) {
            String letters = w.replaceAll("[^A-Za-z]", "");
            if (letters.length() >= 3 && letters.equals(letters.toUpperCase(Locale.ROOT))) {
                run++;
            }
        }
        return run > 0;
    }
}
