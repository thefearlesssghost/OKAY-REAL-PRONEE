package com.pronemod.dialogue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the line bank. One line per row, four fields split by '|':
 *
 *   kind | topics | conditions | text
 *
 *   greet      | how_are_you |                    | Hey, how's it going?
 *   antagonize | tease_food  | held=meat_cooked   | Want some? Too bad.
 *   reply      | how_are_you | mood=friendly job=farmer | Fine, just bored. Watching wheat grow.
 *   reply      | @open       | held=meat_cooked   | Is that pork? Smells wonderful.
 *   refuse     | -           |                    | Shop's closed. For you, anyway.
 *
 * Conditions are key=value pairs separated by spaces; commas mean "any of". Lines starting with # are notes.
 * A "topics" header row lists the topics and which of them are open (see DialogueSelector):
 *
 *   topics greet      | hello* how_are_you compliment ...
 */
public final class DialogueBank {
    public final List<DialogueLine> lines = new ArrayList<DialogueLine>();
    /** Every topic a player can bring up, by direction ("greet" / "antagonize"). */
    public final Map<String, List<String>> topicsByDir = new LinkedHashMap<String, List<String>>();
    /** Topics that are just an opener ("Hello."): a villager is free to talk about something else instead. */
    public final Set<String> openTopics = new HashSet<String>();
    public final List<String> errors = new ArrayList<String>();

    public static DialogueBank load(InputStream in) throws IOException {
        return new DialogueBank().read(in);
    }

    /** Adds the rows of another file (the event lines live in their own file) to this bank. */
    public DialogueBank read(InputStream in) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String row;
        int n = 0;
        while ((row = reader.readLine()) != null) {
            n++;
            parse(row, n);
        }
        return this;
    }

    /**
     * Adds the lines of a player's own file after checking each against the game's tag vocabulary and the topics
     * known so far. Lines with a typo'd tag, an unknown topic or no text are left out and reported, never half-used.
     * Returns how many were added.
     */
    public int merge(DialogueBank other, String source, List<String> report) {
        for (String e : other.errors) {
            report.add(source + ", line " + e);
        }
        for (Map.Entry<String, List<String>> e : other.topicsByDir.entrySet()) {
            List<String> mine = topicsByDir.get(e.getKey());
            if (mine == null) {
                mine = new ArrayList<String>();
                topicsByDir.put(e.getKey(), mine);
            }
            for (String t : e.getValue()) {
                if (!mine.contains(t)) {
                    mine.add(t);
                }
            }
        }
        openTopics.addAll(other.openTopics);
        Set<String> known = new HashSet<String>();
        for (List<String> t : topicsByDir.values()) {
            known.addAll(t);
        }
        int added = 0;
        for (DialogueLine line : other.lines) {
            String problem = null;
            for (Map.Entry<String, Set<String>> c : line.conditions.entrySet()) {
                for (String v : c.getValue()) {
                    problem = problem != null ? problem : TagVocabulary.check(c.getKey(), v);
                }
            }
            if (problem == null && line.isPlayerLine() && !known.contains(line.topic())) {
                problem = "topic '" + line.topic() + "' isn't in a topics row";
            }
            if (problem == null && line.kind == DialogueLine.Kind.REPLY) {
                for (String t : line.topics) {
                    if (!t.startsWith("@") && !t.equals("*") && !known.contains(t)) {
                        problem = "reply topic '" + t + "' doesn't exist";
                    }
                }
            }
            if (problem == null) {
                problem = Slots.check(line);
            }
            if (problem == null) {
                problem = Questions.check(line);
            }
            if (problem == null && line.text.length() > MAX_TEXT) {
                problem = "text is longer than " + MAX_TEXT + " characters";
            }
            if (problem != null) {
                report.add(source + ", line " + line.sourceLine + ": " + problem + " (line skipped)");
                continue;
            }
            DialogueLine copy = new DialogueLine(lines.size(), line.kind, new ArrayList<String>(line.topics),
                    new HashMap<String, Set<String>>(line.conditions), line.text, line.sourceLine,
                    new HashMap<String, String>(line.sets));
            copy.tones = line.tones;
            lines.add(copy);
            added++;
        }
        return added;
    }

    public static final int MAX_TEXT = 220;

    public String directionOf(String topic) {
        for (Map.Entry<String, List<String>> e : topicsByDir.entrySet()) {
            if (e.getValue().contains(topic)) {
                return e.getKey();
            }
        }
        return null;
    }

    private void parse(String row, int n) {
        String line = row.trim();
        if (line.isEmpty() || line.startsWith("#")) {
            return;
        }
        String[] parts = line.split("\\|", -1);
        if (line.startsWith("topics ")) {
            if (parts.length != 2) {
                errors.add(n + ": topics row needs 'topics <dir> | <topic> <topic>...'");
                return;
            }
            String dir = parts[0].trim().substring("topics ".length()).trim();
            List<String> topics = new ArrayList<String>();
            for (String t : parts[1].trim().split("\\s+")) {
                if (t.endsWith("*")) {
                    t = t.substring(0, t.length() - 1);
                    openTopics.add(t);
                }
                topics.add(t);
            }
            topicsByDir.put(dir, topics);
            return;
        }
        if (parts.length != 4) {
            errors.add(n + ": expected 4 fields split by '|', got " + parts.length);
            return;
        }
        DialogueLine.Kind kind;
        String k = parts[0].trim();
        if (k.equals("greet")) {
            kind = DialogueLine.Kind.GREET;
        } else if (k.equals("antagonize")) {
            kind = DialogueLine.Kind.ANTAGONIZE;
        } else if (k.equals("goodbye")) {
            kind = DialogueLine.Kind.GOODBYE;
        } else if (k.equals("reply")) {
            kind = DialogueLine.Kind.REPLY;
        } else if (k.equals("refuse")) {
            kind = DialogueLine.Kind.REFUSE;
        } else {
            errors.add(n + ": unknown kind '" + k + "'");
            return;
        }
        List<String> topics = new ArrayList<String>();
        for (String t : parts[1].trim().split("[\\s,]+")) {
            if (!t.isEmpty() && !t.equals("-")) {
                topics.add(t);
            }
        }
        Map<String, Set<String>> conditions = new HashMap<String, Set<String>>();
        Map<String, String> sets = new HashMap<String, String>();
        Set<String> tones = new java.util.TreeSet<String>();
        for (String c : parts[2].trim().split("\\s+")) {
            if (c.isEmpty()) {
                continue;
            }
            int eq = c.indexOf('=');
            if (eq <= 0) {
                errors.add(n + ": condition '" + c + "' should look like key=value");
                continue;
            }
            if (c.substring(0, eq).equals("tone")) {
                for (String t : c.substring(eq + 1).split(",")) {
                    if (TagVocabulary.TONES.contains(t)) {
                        tones.add(t);
                    } else {
                        errors.add(n + ": unknown tone '" + t + "' (tones: " + TagVocabulary.TONES + ")");
                    }
                }
                continue;
            }
            if (c.substring(0, eq).equals("sets")) {
                String[] kv = c.substring(eq + 1).split(":", 2);
                if (kv.length != 2) {
                    errors.add(n + ": sets should look like sets=key:value");
                } else {
                    sets.put(kv[0], kv[1]);
                }
                continue;
            }
            Set<String> values = conditions.get(c.substring(0, eq));
            if (values == null) {
                values = new HashSet<String>();
                conditions.put(c.substring(0, eq), values);
            }
            values.addAll(Arrays.asList(c.substring(eq + 1).split(",")));
        }
        String text = parts[3].trim();
        if (text.isEmpty()) {
            errors.add(n + ": no text");
            return;
        }
        if (kind != DialogueLine.Kind.REFUSE && topics.isEmpty()) {
            errors.add(n + ": no topic");
            return;
        }
        DialogueLine made = new DialogueLine(lines.size(), kind, topics, conditions, text, n, sets);
        made.tones = Collections.unmodifiableSet(tones);
        lines.add(made);
    }
}
