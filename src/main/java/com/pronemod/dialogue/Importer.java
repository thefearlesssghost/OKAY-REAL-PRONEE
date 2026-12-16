package com.pronemod.dialogue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Turns plain sentences into dialogue rows. Tags come from two places that must agree on what a word means:
 *  - learned affiliations: for every tag (weather=rain, held=bread, job=farmer...) in the existing bank, which words
 *    show up in its lines far more than chance. A new sentence gets a tag when one of its words belongs to it
 *    almost exclusively (precision and lift both high, enough lines to trust).
 *  - the small hand-written rule table (import_rules.txt) for things the bank is too thin to teach.
 * Mood, wit and personality are weak signals: they're only suggested in the notes unless loose is on.
 * The topic is the existing topic whose lines share the most words with the sentence.
 */
public final class Importer {
    /** Condition keys worth learning: situational facts a word can reveal. Event/route/story tags are never guessed. */
    private static final Set<String> LEARN = new HashSet<String>(Arrays.asList("weather", "time", "held", "job",
            "near", "state", "mood", "humor", "personality", "tone"));
    private static final Set<String> WEAK = new HashSet<String>(Arrays.asList("mood", "humor", "personality", "tone"));
    private static final int MIN_LINES = 4;
    private static final double APPLY = 0.78, SUGGEST = 0.5, MIN_LIFT = 3.0;

    private record Rule(String key, String value, boolean high, Set<String> words) { }

    private record Affinity(String tag, String word, int hits, int total, double precision) { }

    public static final class Result {
        public final StringBuilder text = new StringBuilder();
        public int sentences;
        public int tagged;
        public int unplaced;
    }

    private final DialogueBank bank;
    private final List<Rule> rules = new ArrayList<Rule>();
    /** word -> (tag -> lines that have both) and word -> lines that have it. */
    private final Map<String, Map<String, Integer>> together = new HashMap<String, Map<String, Integer>>();
    private final Map<String, Integer> wordLines = new HashMap<String, Integer>();
    private final Map<String, Integer> tagLines = new HashMap<String, Integer>();
    private int totalLines;

    public Importer(DialogueBank bank, InputStream ruleFile) throws IOException {
        this.bank = bank;
        if (ruleFile != null) {
            readRules(ruleFile);
        }
        learn();
    }

    private void readRules(InputStream in) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String row;
        while ((row = r.readLine()) != null) {
            if (row.isBlank() || row.startsWith("#")) {
                continue;
            }
            String[] p = row.split("\\|");
            String[] kv = p.length == 3 ? p[0].trim().split("=") : new String[0];
            if (kv.length != 2) {
                continue;
            }
            Set<String> w = new HashSet<String>();
            for (String t : p[2].trim().split("\\s+")) {
                w.add(t.toLowerCase().replaceAll("[^a-z0-9_']", ""));
            }
            rules.add(new Rule(kv[0], kv[1], p[1].trim().equals("high"), w));
        }
    }

    private void learn() {
        for (DialogueLine line : bank.lines) {
            Set<String> tags = new HashSet<String>();
            for (Map.Entry<String, Set<String>> c : line.conditions.entrySet()) {
                if (LEARN.contains(c.getKey())) {
                    for (String v : c.getValue()) {
                        tags.add(c.getKey() + "=" + v);
                    }
                }
            }
            for (String tone : line.tones) {
                tags.add("tone=" + tone);
            }
            totalLines++;
            for (String t : tags) {
                tagLines.merge(t, 1, Integer::sum);
            }
            for (String w : words(line.text)) {
                wordLines.merge(w, 1, Integer::sum);
                for (String t : tags) {
                    together.computeIfAbsent(w, k -> new HashMap<String, Integer>()).merge(t, 1, Integer::sum);
                }
            }
        }
    }

    /** Strongest learned tag per condition key for these words. */
    private Map<String, Affinity> affinities(Set<String> words) {
        Map<String, Affinity> best = new LinkedHashMap<String, Affinity>();
        for (String w : words) {
            Map<String, Integer> tags = together.get(w);
            if (tags == null) {
                continue;
            }
            int total = wordLines.get(w);
            for (Map.Entry<String, Integer> e : tags.entrySet()) {
                int hits = e.getValue();
                double precision = hits / (double) total;
                double base = tagLines.get(e.getKey()) / (double) Math.max(1, totalLines);
                if (hits < MIN_LINES || precision < SUGGEST || precision / base < MIN_LIFT) {
                    continue;
                }
                String key = e.getKey().substring(0, e.getKey().indexOf('='));
                Affinity old = best.get(key);
                if (old == null || precision > old.precision() || (precision == old.precision() && hits > old.hits())) {
                    best.put(key, new Affinity(e.getKey(), w, hits, total, precision));
                }
            }
        }
        return best;
    }

    public Result convert(List<String> sentences, String source, boolean loose) {
        Result out = new Result();
        out.text.append("# imported from ").append(source).append('\n');
        Set<String> newTopics = new TreeSet<String>();
        StringBuilder rows = new StringBuilder();
        for (String raw : sentences) {
            String text = raw.trim();
            if (text.isEmpty() || text.startsWith("#")) {
                continue;
            }
            String kind = "reply";
            for (String k : new String[] {"greet", "antagonize", "goodbye", "reply"}) {
                if (text.toLowerCase().startsWith(k + ":")) {
                    kind = k;
                    text = text.substring(k.length() + 1).trim();
                }
            }
            if (text.isEmpty()) {
                continue;
            }
            text = text.replace('|', '/');
            if (text.length() > DialogueBank.MAX_TEXT) {
                text = text.substring(0, DialogueBank.MAX_TEXT);
            }
            Set<String> words = words(text);
            Map<String, Set<String>> cond = new LinkedHashMap<String, Set<String>>();
            List<String> notes = new ArrayList<String>();
            for (Map.Entry<String, Affinity> e : affinities(words).entrySet()) {
                Affinity a = e.getValue();
                boolean apply = a.precision() >= APPLY && (!WEAK.contains(e.getKey()) || loose);
                String why = String.format("'%s' is in %d of %d lines with it", a.word(), a.hits(), a.total());
                // a wrong tone does more harm than none (it steers replies), so tone is only ever suggested
                if (!e.getKey().equals("tone") && (apply || (loose && a.precision() >= SUGGEST))) {
                    cond.computeIfAbsent(e.getKey(), k -> new TreeSet<String>()).add(a.tag().substring(e.getKey().length() + 1));
                    notes.add(a.tag() + " (learned: " + why + ")");
                } else {
                    notes.add("maybe " + a.tag() + " (" + why + ")");
                }
            }
            for (Rule r : rules) {
                boolean hit = false;
                for (String w : words) {
                    hit |= r.words.contains(w);
                }
                if (!hit) {
                    continue;
                }
                boolean already = cond.containsKey(r.key) && cond.get(r.key).contains(r.value);
                if ((r.high || loose) && !r.key.equals("tone")) {
                    if (!already && (!cond.containsKey(r.key) || !WEAK.contains(r.key))) {
                        cond.computeIfAbsent(r.key, k -> new TreeSet<String>()).add(r.value);
                        notes.add(r.key + "=" + r.value + " (rule)");
                    }
                } else if (!already) {
                    notes.add("maybe " + r.key + "=" + r.value + " (rule)");
                }
            }
            String topic = closestTopic(kind, words);
            if (topic == null) {
                boolean player = !kind.equals("reply");
                topic = player ? "imported_" + kind : "@open";
                if (player) {
                    newTopics.add(kind);
                }
                out.unplaced++;
                notes.add("no close topic, used " + topic);
            } else {
                notes.add("topic " + topic);
            }
            StringBuilder c = new StringBuilder();
            for (Map.Entry<String, Set<String>> e : cond.entrySet()) {
                c.append(c.length() > 0 ? " " : "").append(e.getKey()).append('=').append(String.join(",", e.getValue()));
            }
            out.tagged += cond.isEmpty() ? 0 : 1;
            out.sentences++;
            rows.append("# ").append(String.join("; ", notes)).append('\n');
            rows.append(kind).append(" | ").append(topic).append(" | ").append(c).append(" | ").append(text).append('\n');
        }
        for (String kind : newTopics) {
            out.text.append("topics ").append(kind).append(" | imported_").append(kind).append('\n');
        }
        out.text.append(rows);
        return out;
    }

    private String closestTopic(String kind, Set<String> words) {
        String topic = null;
        double best = 0.12;
        for (DialogueLine l : bank.lines) {
            boolean side = kind.equals("reply") ? l.kind == DialogueLine.Kind.REPLY
                    : l.isPlayerLine() && l.direction().equals(kind);
            if (!side || l.topics.isEmpty()) {
                continue;
            }
            Set<String> lw = words(l.text);
            int shared = 0;
            for (String w : words) {
                shared += lw.contains(w) ? 1 : 0;
            }
            double score = shared / Math.sqrt((double) words.size() * Math.max(1, lw.size()));
            if (score > best) {
                best = score;
                topic = l.topic();
            }
        }
        return topic;
    }

    static Set<String> words(String s) {
        Set<String> out = new HashSet<String>();
        for (String w : s.toLowerCase().split("[^a-z0-9_']+")) {
            if (w.length() > 2) {
                out.add(w);
            }
        }
        return out;
    }
}
