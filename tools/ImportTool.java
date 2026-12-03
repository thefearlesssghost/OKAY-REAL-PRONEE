import com.pronemod.dialogue.DialogueBank;
import com.pronemod.dialogue.DialogueLine;
import com.pronemod.dialogue.TagVocabulary;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns plain sentences into dialogue rows. One sentence per line; start a line with greet: antagonize: goodbye: or
 * reply: to say what it is (default reply). Keyword rules (tools/import_rules.txt) add conditions; the closest
 * existing topic is picked by shared words. Low-confidence guesses are only suggested unless --loose.
 *
 *   java -cp <classes> ImportTool in.txt out.txt lines.txt tools/import_rules.txt [--loose]
 * The output is ready for config/pronemod/dialogue/; notes above each row say why it got its tags.
 */
public final class ImportTool {
    record Rule(String key, String value, boolean high, Set<String> words) { }

    public static void main(String[] a) throws IOException {
        Path in = Paths.get(a[0]), out = Paths.get(a[1]);
        boolean loose = a.length > 4 && a[4].equals("--loose");
        DialogueBank bank = DialogueBank.load(Files.newInputStream(Paths.get(a[2])));
        List<Rule> rules = new ArrayList<>();
        for (String row : Files.readAllLines(Paths.get(a[3]))) {
            if (row.isBlank() || row.startsWith("#")) continue;
            String[] p = row.split("\\|");
            String[] kv = p[0].trim().split("=");
            Set<String> w = new HashSet<>();
            for (String t : p[2].trim().split("\\s+")) w.add(t.toLowerCase().replaceAll("[^a-z0-9_!]", ""));
            rules.add(new Rule(kv[0], kv[1], p[1].trim().equals("high"), w));
        }
        StringBuilder rows = new StringBuilder("# imported from " + in.getFileName() + "\n");
        String topicRow = null;
        int n = 0, tagged = 0, unplaced = 0;
        for (String raw : Files.readAllLines(in, StandardCharsets.UTF_8)) {
            String text = raw.trim();
            if (text.isEmpty() || text.startsWith("#")) continue;
            String kind = "reply";
            for (String k : new String[]{"greet", "antagonize", "goodbye", "reply"}) {
                if (text.toLowerCase().startsWith(k + ":")) { kind = k; text = text.substring(k.length() + 1).trim(); }
            }
            text = text.replace("|", "/");
            Set<String> words = words(text);
            // conditions from keyword rules
            Map<String, Set<String>> cond = new LinkedHashMap<>();
            List<String> notes = new ArrayList<>();
            for (Rule r : rules) {
                if (Set.copyOf(words).stream().noneMatch(r.words::contains)) continue;
                if (r.high || loose) {
                    cond.computeIfAbsent(r.key, k -> new java.util.TreeSet<>()).add(r.value);
                    notes.add(r.key + "=" + r.value + (r.high ? "" : " (guess)"));
                } else {
                    notes.add("maybe " + r.key + "=" + r.value);
                }
            }
            // topic: the existing topic whose lines share the most words
            String topic = "";
            double best = 0.12;
            for (DialogueLine l : bank.lines) {
                if (!sameSide(kind, l) || l.topics.isEmpty()) continue;
                Set<String> lw = words(l.text);
                int shared = 0;
                for (String w : words) if (lw.contains(w)) shared++;
                double score = shared / Math.sqrt((double) words.size() * Math.max(1, lw.size()));
                if (score > best) { best = score; topic = l.topic(); }
            }
            boolean player = !kind.equals("reply");
            if (topic.isEmpty()) {
                topic = player ? "imported_" + kind : "@open";
                if (player) topicRow = "topics " + kind + " | imported_" + kind;
                unplaced++;
                notes.add("no close topic, used " + topic);
            } else {
                notes.add(String.format("topic %s (match %.2f)", topic, best));
            }
            StringBuilder c = new StringBuilder();
            for (Map.Entry<String, Set<String>> e : cond.entrySet()) {
                if (c.length() > 0) c.append(' ');
                c.append(e.getKey()).append('=').append(String.join(",", e.getValue()));
            }
            if (!cond.isEmpty()) tagged++;
            rows.append("# ").append(String.join("; ", notes)).append('\n');
            rows.append(kind).append(" | ").append(topic).append(" | ").append(c).append(" | ").append(text).append('\n');
            n++;
        }
        if (topicRow != null) rows.insert(0, topicRow + "\n");
        Files.writeString(out, rows.toString());
        // prove the result loads: same checks the game runs
        DialogueBank mine = new DialogueBank();
        mine.read(new ByteArrayInputStream(rows.toString().getBytes(StandardCharsets.UTF_8)));
        List<String> report = new ArrayList<>();
        DialogueBank probe = DialogueBank.load(Files.newInputStream(Paths.get(a[2])));
        int ok = probe.merge(mine, out.getFileName().toString(), report);
        System.out.println(n + " sentences: " + tagged + " got conditions, " + unplaced + " had no close topic; "
                + ok + " pass the game's checks");
        report.forEach(r -> System.out.println(" - " + r));
    }

    static boolean sameSide(String kind, DialogueLine l) {
        return kind.equals("reply") ? l.kind == DialogueLine.Kind.REPLY : l.direction().equals(kind) && l.isPlayerLine();
    }

    static Set<String> words(String s) {
        Set<String> out = new HashSet<>();
        for (String w : s.toLowerCase().split("[^a-z0-9_!']+")) if (w.length() > 2) out.add(w);
        return out;
    }
}
