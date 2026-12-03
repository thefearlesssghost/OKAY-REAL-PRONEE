package com.pronemod.dialogue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One random-event scenario, read from scenarios.txt: a category, a mechanic that decides how it plays, the
 * situations it fits (weather, biome, time of day, how the villager feels about you, their job) and its
 * parameters (the item, the pay...). Pure Java, so the scenario checker can run without Minecraft.
 */
public final class Scenario {
    public static final List<String> CATEGORIES = List.of("requests", "trade", "drama", "comedy", "mystery",
            "nature", "danger");
    public static final List<String> MECHANICS = List.of("carry", "find", "supply", "escort", "choice");
    /** The words BiomeKind gives a place (the game, the scenario file and the checkers all use these). */
    public static final List<String> BIOMES = List.of("plains", "forest", "desert", "snow", "taiga", "savanna",
            "jungle", "swamp", "badlands", "mountain", "shore");
    /** How an event can end, as a villager remembers it. */
    public static final List<String> OUTCOMES = List.of("helped", "refused", "failed");

    public final String id;
    public final String category;
    public final String mechanic;
    public final Map<String, Set<String>> when;
    public final Map<String, String> params;

    Scenario(String id, String category, String mechanic, Map<String, Set<String>> when, Map<String, String> params) {
        this.id = id;
        this.category = category;
        this.mechanic = mechanic;
        this.when = when;
        this.params = params;
    }

    public String param(String key, String fallback) {
        String v = params.get(key);
        return v == null ? fallback : v.replace('_', ' ');
    }

    public boolean has(String key) {
        return params.containsKey(key);
    }

    /** A comma list parameter ("bread,wheat") as raw ids (underscores kept: they're item ids). */
    public List<String> list(String key) {
        String v = params.get(key);
        return v == null || v.isEmpty() ? new ArrayList<String>() : new ArrayList<String>(Arrays.asList(v.split(",")));
    }

    /** A range parameter "2-4" (or a single "3") as {low, high}. */
    public int[] range(String key, int low, int high) {
        String v = params.get(key);
        if (v == null || v.isEmpty()) {
            return new int[] {low, high};
        }
        try {
            String[] p = v.split("-");
            int a = Integer.parseInt(p[0]);
            int b = p.length > 1 ? Integer.parseInt(p[1]) : a;
            return new int[] {Math.min(a, b), Math.max(a, b)};
        } catch (NumberFormatException e) {
            return new int[] {low, high};
        }
    }

    public int number(String key, int fallback) {
        try {
            return params.containsKey(key) ? Integer.parseInt(params.get(key)) : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** The item's custom name ("Warm Loaf"). */
    public String label() {
        return param("label", id);
    }

    /** How dialogue refers to the item ("a warm loaf"). */
    public String say() {
        return param("say", "the " + label().toLowerCase());
    }

    /** Whether this scenario fits the situation (every key it names must match one of its values). */
    public boolean fits(Facts facts) {
        for (Map.Entry<String, Set<String>> c : when.entrySet()) {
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
        return true;
    }

    /** More specific scenarios (more constraints) come up a little more often when they fit. */
    public double weight() {
        return 1.0D + 0.45D * when.size();
    }

    /** The stage topics this mechanic needs a line for (for each scenario, in some form). */
    public List<String> stages() {
        List<String> s = new ArrayList<String>();
        s.add("ev_ask");
        s.add("ev_wait");
        s.add("ev_late");
        switch (mechanic) {
            case "choice":
                s.add("ev_done");
                break;
            case "carry":
                s.addAll(List.of("ev_yes", "ev_no", "ev_nudge", "ev_receive"));
                break;
            case "find":
                s.addAll(List.of("ev_yes", "ev_no", "ev_nudge", "ev_hint", "ev_done"));
                break;
            default: // supply, escort
                s.addAll(List.of("ev_yes", "ev_no", "ev_nudge", "ev_done"));
                break;
        }
        return s;
    }

    @Override
    public String toString() {
        return id + " (" + category + "/" + mechanic + ")";
    }

    static Map<String, Set<String>> newWhen() {
        return new LinkedHashMap<String, Set<String>>();
    }
}
