package com.pronemod.dialogue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads scenarios.txt. One scenario per row, six fields split by '|':
 *
 *   scenario | id | category | mechanic | when | params
 *
 *   scenario | bread_run | requests | carry | weather=clear,rain time=day | item:bread label:Warm_Loaf ...
 *
 * "when" is a list of key=value conditions (commas mean "any of"): weather, biome, time, mood, job, personality,
 * humor. "params" is key:value pairs separated by spaces, underscores standing for spaces in a value.
 */
public final class ScenarioBank {
    public final List<Scenario> scenarios = new ArrayList<Scenario>();
    public final List<String> errors = new ArrayList<String>();

    public static final Set<String> WHEN_KEYS = new HashSet<String>(Arrays.asList("weather", "biome", "time", "mood",
            "job", "personality", "humor"));

    public static ScenarioBank load(InputStream in) throws IOException {
        return new ScenarioBank().read(in);
    }

    /** Adds the rows of another file (a player's own scenarios) to this bank. */
    public ScenarioBank read(InputStream in) throws IOException {
        ScenarioBank bank = this;
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String row;
        int n = 0;
        while ((row = reader.readLine()) != null) {
            n++;
            bank.parse(row, n);
        }
        return this;
    }

    public List<Scenario> inCategory(String category) {
        List<Scenario> out = new ArrayList<Scenario>();
        for (Scenario s : scenarios) {
            if (s.category.equals(category)) {
                out.add(s);
            }
        }
        return out;
    }

    public Scenario byId(String id) {
        for (Scenario s : scenarios) {
            if (s.id.equals(id)) {
                return s;
            }
        }
        return null;
    }

    private void parse(String row, int n) {
        String line = row.trim();
        if (line.isEmpty() || line.startsWith("#")) {
            return;
        }
        String[] p = line.split("\\|", -1);
        if (p.length != 6 || !p[0].trim().equals("scenario")) {
            errors.add(n + ": expected 'scenario | id | category | mechanic | when | params'");
            return;
        }
        String id = p[1].trim();
        String category = p[2].trim();
        String mechanic = p[3].trim();
        if (!Scenario.CATEGORIES.contains(category)) {
            errors.add(n + ": unknown category '" + category + "'");
            return;
        }
        if (!Scenario.MECHANICS.contains(mechanic)) {
            errors.add(n + ": unknown mechanic '" + mechanic + "'");
            return;
        }
        if (byId(id) != null) {
            errors.add(n + ": duplicate scenario id '" + id + "'");
            return;
        }
        Map<String, Set<String>> when = new LinkedHashMap<String, Set<String>>();
        for (String c : p[4].trim().split("\\s+")) {
            if (c.isEmpty()) {
                continue;
            }
            int eq = c.indexOf('=');
            if (eq <= 0 || !WHEN_KEYS.contains(c.substring(0, eq))) {
                errors.add(n + ": bad condition '" + c + "' (keys: " + WHEN_KEYS + ")");
                continue;
            }
            when.put(c.substring(0, eq), new HashSet<String>(Arrays.asList(c.substring(eq + 1).split(","))));
        }
        Map<String, String> params = new LinkedHashMap<String, String>();
        for (String c : p[5].trim().split("\\s+")) {
            if (c.isEmpty()) {
                continue;
            }
            int colon = c.indexOf(':');
            if (colon <= 0) {
                errors.add(n + ": bad parameter '" + c + "' (should look like key:value)");
                continue;
            }
            params.put(c.substring(0, colon), c.substring(colon + 1));
        }
        Scenario s = new Scenario(id, category, mechanic, when, params);
        String missing = missing(s);
        if (missing != null) {
            errors.add(n + ": " + id + " needs " + missing);
            return;
        }
        scenarios.add(s);
    }

    /** What a scenario must say about itself for its mechanic, or null when it's complete. */
    private static String missing(Scenario s) {
        switch (s.mechanic) {
            case "carry":
                return need(s, "item", "label", "say", "target");
            case "find":
                return need(s, "item", "label", "say", "terrain");
            case "supply":
                return need(s, "want", "say", "count");
            case "escort":
                return need(s, "pay");
            default:
                return need(s, "pa", "pb", "fa", "fb");
        }
    }

    private static String need(Scenario s, String... keys) {
        for (String k : keys) {
            if (!s.has(k)) {
                return "'" + k + ":' (" + s.mechanic + ")";
            }
        }
        return null;
    }
}
