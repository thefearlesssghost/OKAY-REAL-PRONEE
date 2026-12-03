package com.pronemod.dialogue;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Everything true about a conversation, as key=value facts: what you're holding, what you're doing, the time,
 * the weather, who the villager is and how they feel about you. A key can hold several values at once
 * (you can be prone and soaking wet and hungry).
 *
 * Keys the line bank uses: dir, mood, age, job, held, state, time, weather, near, history.
 * Pure Java (no Minecraft classes), so the line picker can be tested on its own.
 */
public final class Facts {
    private final Map<String, Set<String>> facts = new HashMap<String, Set<String>>();

    public Facts add(String key, String value) {
        Set<String> values = facts.get(key);
        if (values == null) {
            values = new HashSet<String>();
            facts.put(key, values);
        }
        values.add(value);
        return this;
    }

    public boolean has(String key, String value) {
        Set<String> values = facts.get(key);
        return values != null && values.contains(value);
    }

    public Set<String> get(String key) {
        Set<String> values = facts.get(key);
        return values == null ? Collections.<String>emptySet() : values;
    }

    /** The one value of a single-valued key (mood, dir, age...), or null. */
    public String one(String key) {
        Set<String> values = facts.get(key);
        return values == null || values.isEmpty() ? null : values.iterator().next();
    }

    public Facts copy() {
        Facts c = new Facts();
        for (Map.Entry<String, Set<String>> e : facts.entrySet()) {
            c.facts.put(e.getKey(), new HashSet<String>(e.getValue()));
        }
        return c;
    }

    @Override
    public String toString() {
        return facts.toString();
    }
}
