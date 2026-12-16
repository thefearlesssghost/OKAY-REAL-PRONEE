package com.pronemod.dialogue;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * Blanks a line can leave for the moment it's said: {item} is what the player is holding ("diamond sword") and
 * {job} is the villager's trade. A line using {item} must also say which items it fits (a held= condition that
 * isn't just none/other), so it can never come out as "nice other".
 */
public final class Slots {
    private static final Pattern A_ITEM = Pattern.compile("\\b([Aa]) \\{item\\}");

    private Slots() {
    }

    /** The most specific held item's name, or null if nothing nameable is held. */
    public static String item(Facts f) {
        Set<String> held = f.get("held");
        if (held.contains("sword_netherite")) return "netherite sword";
        if (held.contains("sword_diamond")) return "diamond sword";
        if (held.contains("pickaxe_diamond")) return "diamond pickaxe";
        if (held.contains("enchanted_book")) return "enchanted book";
        for (String h : held) {
            if (h.equals("none") || h.equals("other") || h.equals("compass")) {
                continue;
            }
            switch (h) {
                case "meat_cooked": return "cooked meat";
                case "meat_raw": return "raw meat";
                case "marshmallow_golden": return "golden marshmallow";
                case "marshmallow_burnt": return "burnt marshmallow";
                case "bread": return "loaf of bread";
                default: return h.replace('_', ' ');
            }
        }
        return null;
    }

    public static String job(Facts f) {
        String j = f.one("job");
        return j == null || j.equals("none") || j.equals("nitwit") ? "villager" : j;
    }

    public static boolean usesItem(String text) {
        return text.contains("{item}");
    }

    /** Null if a line's slots make sense, else what's wrong. */
    public static String check(DialogueLine line) {
        // random-event lines fill {item} from their scenario, not from the player's hand
        boolean scripted = line.conditions.containsKey("scenario") || line.conditions.containsKey("event");
        for (String t : line.topics) {
            scripted |= t.startsWith("ev_");
        }
        if (usesItem(line.text) && !scripted) {
            Set<String> held = line.conditions.get("held");
            boolean ok = false;
            if (held != null) {
                for (String h : held) {
                    ok |= !h.equals("none") && !h.equals("other");
                }
            }
            if (!ok) {
                return "{item} needs a held= condition naming real items";
            }
        }
        if (line.text.contains("{victim}") && !line.conditions.containsKey("gossip")) {
            return "{victim} needs a gossip= condition";
        }
        return null;
    }

    /** Fills {item} and {job}. Leaves {player} for the caller. */
    public static String fill(String text, Facts f) {
        if (text.indexOf('{') < 0) {
            return text;
        }
        if (text.contains("{item}")) {
            String item = item(f);
            if (item == null) {
                item = "thing"; // can't happen for a line that passed check(), but never show a raw blank
            }
            if ("aeiou".indexOf(item.charAt(0)) >= 0) {
                text = A_ITEM.matcher(text).replaceAll("$1n {item}"); // "an emerald", "an axe"
            }
            text = text.replace("{item}", item);
        }
        if (text.contains("{victim}")) {
            String v = f.one("victim");
            text = text.replace("{victim}", v == null || v.equals("villager") ? "neighbour" : v);
        }
        return text.contains("{job}") ? text.replace("{job}", job(f)) : text;
    }
}
