import com.pronemod.dialogue.DialogueBank;
import com.pronemod.dialogue.DialogueLine;
import com.pronemod.dialogue.DialogueSelector;
import com.pronemod.dialogue.Facts;
import com.pronemod.dialogue.Scenario;
import com.pronemod.dialogue.ScenarioBank;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks that random-event dialogue follows the tag system. Run it after any change to events.txt, scenarios.txt
 * or the tags the game produces:
 *
 *   javac -d build/sim src/main/java/com/pronemod/dialogue/*.java tools/DialogueSim.java tools/EventSim.java
 *   java -cp build/sim EventSim src/main/resources/assets/pronemod/dialogue/lines.txt [cycles] [report.md]
 *
 * 1. Structure: event lines can only be said by events (an ev_ topic, locked by scenario= or event=), player
 *    lines never use ev_ topics, "past" lines are only first words, every scenario has the lines its mechanic
 *    needs, and every {blank} in a line is one that scenario fills in.
 * 2. Cycles: every scenario is played through again and again in random situations that fit its "when" (weather,
 *    biome, time, mood, job, personality, humor): each stage must find a line, the line must really hold in that
 *    situation, belong to this scenario or its category, and come out with no blanks left over.
 * 3. Memory: every category and outcome a villager can remember has a line for each mood that can bring it up.
 * 4. Coverage: which situations have too few scenarios, which lines never come up, which stages are repetitive.
 */
public final class EventSim {
    static final String[] WEATHER = {"clear", "clear", "clear", "rain", "thunder"};
    static final String[] TIME = {"day", "day", "night"};
    static final String[] MOODS = {"friendly", "neutral", "neutral", "annoyed"};
    static final String[] BIOMES = {"plains", "plains", "forest", "desert", "snow", "taiga", "savanna", "jungle",
            "swamp", "badlands", "mountain", "shore"};
    static final String[] JOBS = {"none", "nitwit", "armorer", "butcher", "cartographer", "cleric", "farmer",
            "fisherman", "fletcher", "leatherworker", "librarian", "mason", "shepherd", "toolsmith", "weaponsmith"};
    static final String[] PERSONALITIES = {"cheerful", "grumpy", "shy", "chatty", "proud"};

    static final Map<String, Set<String>> BLANKS = new HashMap<String, Set<String>>();

    static {
        BLANKS.put("carry", set("item", "target", "where", "pay"));
        BLANKS.put("find", set("item", "where", "pay"));
        BLANKS.put("supply", set("item", "pay"));
        BLANKS.put("escort", set("pay"));
        BLANKS.put("choice", set("pay"));
    }

    static Set<String> set(String... v) {
        return new HashSet<String>(Arrays.asList(v));
    }

    final DialogueBank bank;
    final ScenarioBank scenarios;
    final DialogueSelector selector;
    final List<String> problems = new ArrayList<String>();
    final List<String> report = new ArrayList<String>();
    final Set<Integer> said = new HashSet<Integer>();
    final Map<String, Integer> lineUses = new HashMap<String, Integer>();

    EventSim(DialogueBank bank, ScenarioBank scenarios) {
        this.bank = bank;
        this.scenarios = scenarios;
        this.selector = new DialogueSelector(bank);
    }

    public static void main(String[] args) throws IOException {
        String path = args.length > 0 ? args[0] : "src/main/resources/assets/pronemod/dialogue/lines.txt";
        int cycles = args.length > 1 ? Integer.parseInt(args[1]) : 300;
        String reportPath = args.length > 2 ? args[2] : "tools/event_report.md";
        DialogueBank bank = DialogueSim.loadBank(path);
        java.io.File dir = new java.io.File(path).getAbsoluteFile().getParentFile();
        ScenarioBank sb;
        InputStream in = new FileInputStream(new java.io.File(dir, "scenarios.txt"));
        try {
            sb = ScenarioBank.load(in);
        } finally {
            in.close();
        }
        EventSim sim = new EventSim(bank, sb);
        sim.run(cycles);
        PrintWriter out = new PrintWriter(new FileWriter(reportPath));
        for (String line : sim.report) {
            out.println(line);
        }
        out.close();
        System.out.println("Scenarios: " + sb.scenarios.size() + ", event lines: " + sim.eventLines().size()
                + ", cycles per scenario: " + cycles);
        System.out.println("Problems: " + sim.problems.size());
        for (String p : sim.problems) {
            System.out.println("  " + p);
        }
        System.out.println("Report: " + reportPath);
        if (!sim.problems.isEmpty()) {
            System.exit(1);
        }
    }

    List<DialogueLine> eventLines() {
        List<DialogueLine> out = new ArrayList<DialogueLine>();
        for (DialogueLine l : bank.lines) {
            if (l.kind == DialogueLine.Kind.REPLY && isEventLine(l)) {
                out.add(l);
            }
        }
        return out;
    }

    static boolean isEventTopic(String t) {
        return t.startsWith("ev_");
    }

    static boolean isEventLine(DialogueLine l) {
        for (String t : l.topics) {
            if (isEventTopic(t)) {
                return true;
            }
        }
        return false;
    }

    void run(int cycles) {
        report.add("# Random event checks");
        report.add("");
        problems.addAll(bank.errors);
        problems.addAll(scenarios.errors);
        problems.addAll(DialogueSim.lint(bank));
        structure();
        memory();
        cycleAll(cycles);
        coverage();
    }

    // ------------------------------------------------------------------ 1. structure

    void structure() {
        Set<String> lockKeys = set("scenario", "event", "mechanic", "choice");
        Map<String, Map<String, Integer>> have = new HashMap<String, Map<String, Integer>>();
        for (DialogueLine l : bank.lines) {
            boolean ev = l.kind == DialogueLine.Kind.REPLY && isEventLine(l);
            boolean locked = false;
            for (String k : lockKeys) {
                locked |= l.conditions.containsKey(k);
            }
            if (l.isPlayerLine() || l.kind == DialogueLine.Kind.REFUSE) {
                for (String t : l.topics) {
                    if (isEventTopic(t)) {
                        problems.add("line " + l.sourceLine + ": a line you say uses an event topic (" + t + ")");
                    }
                }
                if (locked) {
                    problems.add("line " + l.sourceLine + ": a line you say carries an event lock tag");
                }
                continue;
            }
            if (ev) {
                if (!l.conditions.containsKey("scenario") && !l.conditions.containsKey("event")) {
                    problems.add("line " + l.sourceLine + ": event line isn't locked (needs scenario= or event=)");
                }
                for (String t : l.topics) {
                    if (!isEventTopic(t)) {
                        problems.add("line " + l.sourceLine + ": event line mixes in the ordinary topic " + t);
                    }
                }
                if (l.conditions.containsKey("past") || l.conditions.containsKey("outcome")) {
                    problems.add("line " + l.sourceLine + ": event line uses past/outcome (those are for ordinary chat)");
                }
                lockedLine(l, have);
            } else {
                if (locked) {
                    problems.add("line " + l.sourceLine + ": ordinary line carries an event lock tag; it'd never fire");
                }
                boolean past = l.conditions.containsKey("past") || l.conditions.containsKey("outcome");
                if (past) {
                    if (!(l.conditions.containsKey("past") && l.conditions.containsKey("outcome"))) {
                        problems.add("line " + l.sourceLine + ": past and outcome go together");
                    }
                    if (!l.conditions.containsKey("last") || !l.conditions.get("last").contains("none")) {
                        problems.add("line " + l.sourceLine + ": a remembered event is brought up in first words (last=none)");
                    }
                    for (String t : l.topics) {
                        if (!t.equals("@greet") && !t.equals("@antagonize") && !t.equals("@open")) {
                            problems.add("line " + l.sourceLine + ": past lines answer @greet/@antagonize/@open, not " + t);
                        }
                    }
                }
            }
            checkBlanks(l);
        }
        for (Scenario s : scenarios.scenarios) {
            Map<String, Integer> mine = have.get(s.id);
            if (mine == null) {
                mine = new HashMap<String, Integer>();
            }
            for (String need : requiredOwn(s)) {
                if (!mine.containsKey(need)) {
                    problems.add(s + " has no own line for " + need);
                }
            }
        }
        report.add("## Structure");
        report.add("");
        report.add("Event lines: " + eventLines().size() + " across " + scenarios.scenarios.size()
                + " scenarios in " + Scenario.CATEGORIES.size() + " categories.");
        report.add("");
    }

    /** The lines a scenario must write itself (the category's general lines cover the rest). */
    static List<String> requiredOwn(Scenario s) {
        List<String> need = new ArrayList<String>();
        need.add("ev_ask");
        switch (s.mechanic) {
            case "carry":
                need.add("ev_receive");
                break;
            case "choice":
                need.add("ev_done:a");
                need.add("ev_done:b");
                break;
            default:
                need.add("ev_done");
                break;
        }
        return need;
    }

    void lockedLine(DialogueLine l, Map<String, Map<String, Integer>> have) {
        Set<String> ids = l.conditions.get("scenario");
        if (ids == null) {
            return;
        }
        for (String id : ids) {
            if (scenarios.byId(id) == null) {
                problems.add("line " + l.sourceLine + ": scenario '" + id + "' doesn't exist");
                continue;
            }
            Scenario s = scenarios.byId(id);
            if (l.conditions.containsKey("event") && !l.conditions.get("event").contains(s.category)) {
                problems.add("line " + l.sourceLine + ": scenario " + id + " is in " + s.category + ", not "
                        + l.conditions.get("event"));
            }
            Map<String, Integer> m = have.get(id);
            if (m == null) {
                m = new HashMap<String, Integer>();
                have.put(id, m);
            }
            for (String t : l.topics) {
                Set<String> ch = l.conditions.get("choice");
                if (t.equals("ev_done") && ch != null) {
                    for (String c : ch) {
                        m.put("ev_done:" + c, 1);
                    }
                } else {
                    m.put(t, 1);
                }
            }
            if (s.mechanic.equals("choice") && l.topics.contains("ev_done") && !l.conditions.containsKey("choice")) {
                problems.add("line " + l.sourceLine + ": a choice scenario's ev_done needs choice=a or choice=b");
            }
        }
    }

    static final Pattern BLANK = Pattern.compile("\\{([a-z_]+)\\}");

    void checkBlanks(DialogueLine l) {
        // only the scenario events fill blanks from scenarios (older events and gossip have their own)
        if (!isEventLine(l) || !(l.conditions.containsKey("scenario") || l.conditions.containsKey("event"))) {
            return;
        }
        Matcher m = BLANK.matcher(l.text);
        while (m.find()) {
            String b = m.group(1);
            if (b.equals("player")) {
                continue;
            }
            Set<String> mechs = new HashSet<String>();
            if (l.conditions.containsKey("scenario")) {
                for (String id : l.conditions.get("scenario")) {
                    Scenario s = scenarios.byId(id);
                    if (s != null) {
                        mechs.add(s.mechanic);
                    }
                }
            } else if (l.conditions.containsKey("mechanic")) {
                mechs.addAll(l.conditions.get("mechanic"));
            }
            if (mechs.isEmpty()) {
                problems.add("line " + l.sourceLine + ": {" + b + "} in a line that doesn't say which mechanic fills it"
                        + " (add mechanic=...)");
                continue;
            }
            for (String mech : mechs) {
                if (BLANKS.get(mech) == null || !BLANKS.get(mech).contains(b)) {
                    problems.add("line " + l.sourceLine + ": {" + b + "} isn't filled in by a " + mech + " scenario");
                }
            }
        }
    }

    // ------------------------------------------------------------------ 2. cycles

    static String pick(String[] a, Random r) {
        return a[r.nextInt(a.length)];
    }

    /** The facts a scenario is chosen against (what ScenarioEvent.context builds in the game). */
    static Facts context(Random r) {
        Facts f = new Facts();
        f.add("mood", pick(MOODS, r));
        f.add("time", pick(TIME, r));
        String w = pick(WEATHER, r);
        f.add("weather", w);
        if (w.equals("thunder")) {
            f.add("weather", "rain");
        }
        f.add("biome", pick(BIOMES, r));
        f.add("job", pick(JOBS, r));
        f.add("personality", pick(PERSONALITIES, r));
        f.add("humor", r.nextInt(100) < 25 ? "dry" : "sincere");
        return f;
    }

    void cycleAll(int cycles) {
        Random rand = new Random(20261203L);
        Map<String, Integer> stageMisses = new TreeMap<String, Integer>();
        Map<String, double[]> perScenario = new LinkedHashMap<String, double[]>();
        int total = 0;
        for (Scenario s : scenarios.scenarios) {
            int ran = 0;
            int attempts = 0;
            Set<Integer> used = new HashSet<Integer>();
            while (ran < cycles && attempts < cycles * 80) {
                attempts++;
                Facts ctx = context(rand);
                if (!s.fits(ctx)) {
                    continue;
                }
                ran++;
                total++;
                play(s, ctx, rand, used, stageMisses);
            }
            if (ran == 0) {
                problems.add(s + " never fits any situation (its 'when' can't be true)");
            }
            perScenario.put(s.id, new double[] {ran, used.size()});
        }
        report.add("## Cycles");
        report.add("");
        report.add(total + " runs: each scenario played through its stages in random situations that fit its 'when'.");
        if (stageMisses.isEmpty()) {
            report.add("Every stage found a line, every line held in its situation, every blank was filled.");
        } else {
            for (Map.Entry<String, Integer> e : stageMisses.entrySet()) {
                report.add("- " + e.getKey() + ": " + e.getValue());
            }
        }
        report.add("");
    }

    /** Subs a scenario of this mechanic fills in (fake values: only their presence matters). */
    static Map<String, String> subsFor(Scenario s) {
        Map<String, String> m = new HashMap<String, String>();
        for (String b : BLANKS.get(s.mechanic)) {
            m.put(b, "<" + b + ">");
        }
        return m;
    }

    void play(Scenario s, Facts ctx, Random rand, Set<Integer> used, Map<String, Integer> misses) {
        List<String> stages = new ArrayList<String>(s.stages());
        // a choice plays out both ways
        List<String> choices = s.mechanic.equals("choice") ? Arrays.asList("a", "b") : Arrays.asList((String) null);
        for (String choice : choices) {
            for (String stage : stages) {
                Facts f = ctx.copy();
                f.add("scenario", s.id);
                f.add("event", s.category);
                f.add("mechanic", s.mechanic);
                f.add("age", "adult");
                if (choice != null && (stage.equals("ev_done"))) {
                    f.add("choice", choice);
                }
                java.util.ArrayDeque<Integer> recent = new java.util.ArrayDeque<Integer>();
                DialogueLine line = selector.pickTopic(f, stage, rand, recent);
                if (line == null) {
                    String key = s.id + " has no line for " + stage + (choice != null && stage.equals("ev_done")
                            ? " (choice " + choice + ")" : "");
                    if (misses.merge(key, 1, Integer::sum) == 1) {
                        problems.add(key + ", first in " + describe(ctx));
                    }
                    continue;
                }
                check(s, f, line, stage, misses);
                used.add(line.id);
                said.add(line.id);
                lineUses.merge(s.id + "/" + stage, 1, Integer::sum);
            }
            // a choice ends with a last word (ev_after): it's optional, but if there is one it must hold
            if (choice != null) {
                Facts f = ctx.copy();
                f.add("scenario", s.id).add("event", s.category).add("mechanic", s.mechanic).add("choice", choice)
                        .add("age", "adult");
                DialogueLine line = selector.pickTopic(f, "ev_after", rand, null);
                if (line == null) {
                    String key = s.id + " has no ev_after line (choice " + choice + ")";
                    if (misses.merge(key, 1, Integer::sum) == 1) {
                        problems.add(key + ", first in " + describe(ctx));
                    }
                } else {
                    check(s, f, line, "ev_after", misses);
                    said.add(line.id);
                }
            }
        }
    }

    void check(Scenario s, Facts f, DialogueLine line, String stage, Map<String, Integer> misses) {
        String where = "line " + line.sourceLine + " (" + s.id + "/" + stage + ")";
        if (!DialogueSelector.holds(line, f, true)) {
            problems.add(where + " was picked but doesn't hold in " + f);
        }
        Set<String> sc = line.conditions.get("scenario");
        if (sc != null && !sc.contains(s.id)) {
            problems.add(where + " belongs to " + sc + ", not this scenario");
        }
        Set<String> ev = line.conditions.get("event");
        if (ev != null && !ev.contains(s.category)) {
            problems.add(where + " belongs to category " + ev + ", not " + s.category);
        }
        if (sc == null && ev == null) {
            problems.add(where + " is locked to nothing");
        }
        // fill the blanks the way the game does, and make sure nothing is left over
        String text = line.text;
        for (Map.Entry<String, String> e : subsFor(s).entrySet()) {
            text = text.replace("{" + e.getKey() + "}", e.getValue());
        }
        text = text.replace("{player}", "Steve");
        Matcher m = BLANK.matcher(text);
        if (m.find()) {
            String key = where + " leaves {" + m.group(1) + "} unfilled";
            if (misses.merge(key, 1, Integer::sum) == 1) {
                problems.add(key);
            }
        }
    }

    static String describe(Facts f) {
        return f.one("weather") + "/" + f.one("time") + "/" + f.one("biome") + "/" + f.one("mood") + "/"
                + f.one("job") + "/" + f.one("personality") + "/" + f.one("humor");
    }

    // ------------------------------------------------------------------ 3. memory

    void memory() {
        report.add("## Memory");
        report.add("");
        StringBuilder gaps = new StringBuilder();
        for (String cat : Scenario.CATEGORIES) {
            boolean canFail = false;
            for (Scenario s : scenarios.inCategory(cat)) {
                canFail |= !s.mechanic.equals("choice");
            }
            for (String outcome : new String[] {"helped", "refused", "failed"}) {
                if (outcome.equals("failed") && !canFail) {
                    continue;
                }
                for (String mood : new String[] {"friendly", "neutral", "annoyed"}) {
                    if (outcome.equals("helped") && mood.equals("annoyed")) {
                        continue; // an annoyed villager doesn't gush about how you helped
                    }
                    Facts f = new Facts();
                    f.add("mood", mood).add("age", "adult").add("last", "none").add("past", cat)
                            .add("outcome", outcome).add("job", "farmer").add("personality", "chatty")
                            .add("humor", "sincere");
                    boolean any = false;
                    for (DialogueLine l : bank.lines) {
                        if (l.kind == DialogueLine.Kind.REPLY && l.topics.contains("@greet")
                                && l.conditions.containsKey("past") && DialogueSelector.holds(l, f, true)) {
                            any = true;
                            break;
                        }
                    }
                    if (!any) {
                        String key = "no 'remembers' line for " + cat + "/" + outcome + " when " + mood;
                        problems.add(key);
                        gaps.append("- ").append(key).append("\n");
                    }
                }
            }
        }
        report.add(gaps.length() == 0 ? "Every category has a line for every outcome and mood a villager can remember it in."
                : gaps.toString());
        report.add("");
    }

    // ------------------------------------------------------------------ 4. coverage

    void coverage() {
        report.add("## Coverage");
        report.add("");
        // how many scenarios fit each situation
        int minFit = Integer.MAX_VALUE;
        String minAt = "";
        Map<String, Integer> byBiome = new TreeMap<String, Integer>();
        Map<String, Integer> byBiomeMin = new TreeMap<String, Integer>();
        double sum = 0;
        int n = 0;
        for (String biome : new HashSet<String>(Arrays.asList(BIOMES))) {
            int bMin = Integer.MAX_VALUE;
            for (String weather : new String[] {"clear", "rain", "thunder"}) {
                for (String time : new String[] {"day", "night"}) {
                    for (String mood : new String[] {"friendly", "neutral", "annoyed"}) {
                        Facts f = new Facts();
                        f.add("biome", biome).add("weather", weather).add("time", time).add("mood", mood)
                                .add("job", "farmer").add("personality", "chatty").add("humor", "sincere");
                        if (weather.equals("thunder")) {
                            f.add("weather", "rain");
                        }
                        int fit = 0;
                        Set<String> cats = new HashSet<String>();
                        for (Scenario s : scenarios.scenarios) {
                            if (s.fits(f)) {
                                fit++;
                                cats.add(s.category);
                            }
                        }
                        sum += fit;
                        n++;
                        bMin = Math.min(bMin, fit);
                        if (fit < minFit) {
                            minFit = fit;
                            minAt = biome + "/" + weather + "/" + time + "/" + mood;
                        }
                        if (fit < 4) {
                            problems.add("only " + fit + " scenarios fit " + biome + "/" + weather + "/" + time + "/"
                                    + mood + " (villagers there would hardly ever have an event)");
                        }
                    }
                }
            }
            byBiomeMin.put(biome, bMin);
        }
        report.add(String.format("Scenarios that fit a situation (biome x weather x time x mood, %d of them): average %.1f,"
                + " fewest %d at %s.", n, sum / n, minFit, minAt));
        report.add("");
        report.add("Fewest fitting scenarios by biome: " + byBiomeMin);
        report.add("");
        // the lines that never came up in the cycles
        int never = 0;
        List<String> examples = new ArrayList<String>();
        for (DialogueLine l : eventLines()) {
            if (!said.contains(l.id)) {
                never++;
                if (examples.size() < 12) {
                    examples.add("line " + l.sourceLine + " " + l.conditions + " " + l.text);
                }
            }
        }
        report.add("Event lines that no cycle picked: " + never + " of " + eventLines().size()
                + " (the general ones in a category that only some situations reach are expected)");
        for (String e : examples) {
            report.add("- " + e);
        }
        report.add("");
        // every scenario's choice of lines: scenarios can only say their own ask line
        report.add("## Scenario table");
        report.add("");
        report.add("| category | scenario | mechanic | fits | own lines |");
        report.add("|---|---|---|---|---|");
        Map<String, Integer> own = new HashMap<String, Integer>();
        for (DialogueLine l : eventLines()) {
            Set<String> ids = l.conditions.get("scenario");
            if (ids != null) {
                for (String id : ids) {
                    own.merge(id, 1, Integer::sum);
                }
            }
        }
        for (Scenario s : scenarios.scenarios) {
            int fits = 0;
            int tries = 3000;
            Random r = new Random(7);
            for (int i = 0; i < tries; i++) {
                if (s.fits(context(r))) {
                    fits++;
                }
            }
            report.add("| " + s.category + " | " + s.id + " | " + s.mechanic + " | " + (100 * fits / tries) + "% | "
                    + own.getOrDefault(s.id, 0) + " |");
        }
        report.add("");
        // pools per category
        report.add("## Category chains");
        report.add("");
        for (String cat : Scenario.CATEGORIES) {
            Map<String, Integer> stages = new TreeMap<String, Integer>();
            for (DialogueLine l : eventLines()) {
                Set<String> ev = l.conditions.get("event");
                if (ev != null && ev.contains(cat) && !l.conditions.containsKey("scenario")) {
                    for (String t : l.topics) {
                        stages.merge(t, 1, Integer::sum);
                    }
                }
            }
            int past = 0;
            for (DialogueLine l : bank.lines) {
                Set<String> p = l.conditions.get("past");
                if (p != null && p.contains(cat)) {
                    past++;
                }
            }
            int sum2 = 0;
            for (int v : stages.values()) {
                sum2 += v;
            }
            report.add("- " + cat + ": " + (sum2 + past) + " chain lines " + stages + " + " + past + " remembered");
        }
    }
}
