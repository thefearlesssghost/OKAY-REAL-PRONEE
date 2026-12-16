import com.pronemod.dialogue.*;
import java.io.FileInputStream;
import java.util.*;

/**
 * How repetitive is the bank, and what never gets said? Plays N random one-to-one talk scenarios (random villager,
 * mood, weather, held item, what's pending...) and measures:
 *  - for each scenario, how likely each possible reply is (so how likely the same line comes back if the
 *    exact situation recurs, ignoring the villager's own "said that lately" memory), and
 *  - which lines are ever picked.
 * Usage: java BankAudit [scenarios=1000] [seed=1] [listUnused=0]
 */
public class BankAudit {
    static final String[] JOBS = TagVocabulary.JOBS;
    static final String[] STATES = {"prone", "sitting", "seated", "by_campfire", "sneaking", "low_health", "hungry", "burning", "wet",
            "pumpkin_head", "diamond_armor", "no_armor", "mounted"};
    static final String[] HIST = {"first_meeting", "shopped", "witnessed", "rude", "regular", "heard_bad", "heard_good"};
    static final String[] PERS = {"cheerful", "grumpy", "shy", "chatty", "proud"};

    static <T> T pick(Random r, T[] a) { return a[r.nextInt(a.length)]; }

    static Facts facts(Random r, List<String> routes) {
        Facts f = new Facts();
        f.add("job", r.nextInt(100) < 3 ? "shady" : pick(r, JOBS));
        f.add("age", r.nextInt(100) < 10 ? "baby" : "adult");
        int m = r.nextInt(100);
        String mood = m < 25 ? "friendly" : m < 70 ? "neutral" : m < 95 ? "annoyed" : "furious";
        f.add("mood", mood);
        if (mood.equals("neutral") && r.nextInt(100) < 25) f.add("lean", r.nextBoolean() ? "warm" : "cool");
        f.add("personality", pick(r, PERS));
        f.add("humor", r.nextInt(100) < 25 ? "dry" : "sincere");
        if (r.nextInt(100) < 55) f.add("held", "none");
        else for (String h : pick(r, TagVocabulary.ITEMS)) f.add("held", h);
        f.add("time", r.nextInt(100) < 60 ? "day" : "night");
        int w = r.nextInt(100);
        f.add("weather", w < 70 ? "clear" : w < 92 ? "rain" : "thunder");
        if (r.nextInt(100) < 18) f.add("state", pick(r, STATES));
        if (r.nextInt(100) < 12) f.add("near", r.nextInt(100) < 75 ? "golem" : "zombie");
        if (r.nextInt(100) < 30) f.add("history", pick(r, HIST));
        if (r.nextInt(100) < 25) f.add("route", routes.get(r.nextInt(routes.size())));
        f.add("last", "none");
        if (f.has("humor", "dry") && r.nextInt(100) < 30) {
            f.add("callback", pick(r, new String[]{"sword", "bow", "axe", "emerald", "diamond", "flower", "bread", "book", "map",
                    "fishing_rod", "pickaxe", "fish", "cake", "torch", "shears", "potion", "hoe", "golden_apple"}));
        }
        if (f.has("job", "shady")) f.add("dealer", pick(r, new String[]{"smooth", "twitchy", "showman"}));
        return f;
    }

    public static void main(String[] a) throws Exception {
        int n = a.length > 0 ? Integer.parseInt(a[0]) : 1000;
        long seed = a.length > 1 ? Long.parseLong(a[1]) : 1;
        boolean list = a.length > 2 && a[2].equals("1");
        DialogueBank bank = DialogueBank.load(new FileInputStream("src/main/resources/assets/pronemod/dialogue/lines.txt"));
        DialogueSelector sel = new DialogueSelector(bank);
        List<String> routes = new ArrayList<>(TagVocabulary.VOCAB.get("route"));
        Collections.sort(routes);

        // which lines belong to the one-to-one talk loop at all
        Set<String> playerTopics = new HashSet<>();
        for (DialogueLine l : bank.lines) if (l.isPlayerLine()) playerTopics.add(l.topic());
        Set<String> loopOnly = new HashSet<>(List.of("dismiss", "beat", "wit_respect"));
        Set<Integer> inLoop = new HashSet<>();
        for (DialogueLine l : bank.lines) {
            for (String t : l.topics) {
                if (l.isPlayerLine() || playerTopics.contains(t) || t.startsWith("@") || t.equals("*") || loopOnly.contains(t)) {
                    inLoop.add(l.id);
                }
            }
        }
        // chase / followup topics need setups this sampler doesn't recreate: count them as "not sampled"
        Set<String> skipTopics = new HashSet<>(List.of("followup", "chase_call", "chase_back", "chase_taunt", "chase_shoo", "interrupt"));
        Set<Integer> sampled = new HashSet<>();
        for (DialogueLine l : bank.lines) {
            if (!inLoop.contains(l.id)) continue;
            boolean skip = false;
            for (String t : l.topics) skip |= skipTopics.contains(t);
            if (l.conditions.containsKey("story") || l.conditions.containsKey("ask") || l.conditions.containsKey("chase")
                    || l.conditions.containsKey("group") || l.conditions.containsKey("awkward")) skip = true;
            if (!skip) sampled.add(l.id);
        }

        Random r = new Random(seed);
        Map<String, Integer> thin = new HashMap<>();
        int[] used = new int[bank.lines.size()];
        int[] everPositive = new int[bank.lines.size()];
        int[] over10 = new int[bank.lines.size()];
        int[] appears = new int[bank.lines.size()];
        int[] tally = new int[5]; // N_eff buckets: <3, 3-5, 5-10, 10-20, >=20
        int scenarios = 0, oneOption = 0, topOver50 = 0;
        double sumEff = 0;
        for (int s = 0; s < n; s++) {
            Facts f = facts(r, routes);
            Intent intent = new Intent();
            ArrayDeque<Integer> mine = new ArrayDeque<>();
            long now = 1000;
            int pre = r.nextInt(3);
            String lastDir = "none";
            for (int k = 0; k < pre + 1; k++) {
                boolean measure = k == pre;
                int d = r.nextInt(100);
                String dir = d < 52 ? "greet" : d < 90 ? "antagonize" : "goodbye";
                Facts cur = f.copy();
                cur.get("last").clear();
                cur.add("last", lastDir);
                Facts ff = cur.copy();
                DialogueLine said = sel.pickPlayerLine(ff, dir, r, mine, null, intent);
                if (said == null) { if (measure) break; else continue; }
                used[said.id]++;
                mine.addLast(said.id);
                lastDir = dir.equals("goodbye") ? "none" : dir;
                intent.afterPlayer(said, now);
                String feel = intent.replyFeel(said);
                Facts after = cur.copy();
                if (feel != null) after.add("feel", feel);
                List<DialogueSelector.Option> opts = sel.options(after, said, new ArrayList<Integer>(), intent);
                if (opts.isEmpty()) { if (measure) break; else continue; }
                double total = 0;
                for (DialogueSelector.Option o : opts) total += o.weight;
                double sq = 0, top = 0;
                for (DialogueSelector.Option o : opts) {
                    double p = o.weight / total;
                    sq += p * p;
                    top = Math.max(top, p);
                    everPositive[o.line.id]++;
                }
                if (measure) {
                    scenarios++;
                    double eff = 1.0 / sq;
                    if (eff < 6) {
                        String cell = said.topic() + " | mood=" + after.one("mood") + (feel != null ? " feel=" + feel : "")
                                + (after.has("humor", "dry") ? " humor=dry" : "")
                                + (after.has("age", "baby") ? " age=baby" : "");
                        thin.merge(cell, 1, Integer::sum);
                    }
                    sumEff += eff;
                    tally[eff < 3 ? 0 : eff < 5 ? 1 : eff < 10 ? 2 : eff < 20 ? 3 : 4]++;
                    if (opts.size() == 1) oneOption++;
                    if (top > 0.5) topOver50++;
                    for (DialogueSelector.Option o : opts) {
                        appears[o.line.id]++;
                        if (o.weight / total > 0.10) over10[o.line.id]++;
                    }
                }
                DialogueLine reply = sel.pickReply(after, said, r, new ArrayList<Integer>(), intent);
                if (reply != null) {
                    used[reply.id]++;
                    intent.afterReply(reply);
                    // a second thought, and sometimes the end of the chat
                    if (r.nextInt(100) < (feel == null ? 18 : 45)) {
                        DialogueLine b = sel.pickTopic(after.copy(), "beat", r, new ArrayList<Integer>());
                        if (b != null) used[b.id]++;
                    }
                    if (r.nextInt(100) < 12) {
                        Facts df = after.copy();
                        DialogueLine dm = sel.pickTopic(df, "dismiss", r, new ArrayList<Integer>());
                        if (dm != null) used[dm.id]++;
                    }
                    if (said.topic().startsWith("insult") || said.topic().equals("jab")) {
                        if (after.has("humor", "dry") && r.nextInt(100) < 15) {
                            DialogueLine wr = sel.pickTopic(after.copy(), "wit_respect", r, new ArrayList<Integer>());
                            if (wr != null) used[wr.id]++;
                        }
                    }
                }
                now += 100;
            }
        }
        int total = bank.lines.size();
        int unusedSampled = 0, unusedLoop = 0, neverEligible = 0, usedLoop = 0;
        int loopLines = 0, sampledLines = sampled.size();
        List<DialogueLine> unusedList = new ArrayList<>();
        int habitual = 0, over10Once = 0;
        for (DialogueLine l : bank.lines) {
            if (inLoop.contains(l.id)) loopLines++;
            if (sampled.contains(l.id)) {
                if (used[l.id] == 0) { unusedSampled++; unusedList.add(l); }
                if (everPositive[l.id] == 0 && used[l.id] == 0) neverEligible++;
            }
            if (over10[l.id] > 0) over10Once++;
            if (appears[l.id] >= 3 && over10[l.id] * 2 >= appears[l.id]) habitual++;
        }
        System.out.println("## Bank audit: " + n + " random one-to-one scenarios (seed " + seed + ")");
        System.out.println();
        System.out.println("Lines in the bank: " + total + " (player " + countPlayer(bank) + ", replies " + (total - countPlayer(bank)) + ")");
        System.out.println("In the one-to-one talk loop: " + loopLines + "; sampled by this audit: " + sampledLines
                + " (the rest belong to group, overheard, event, chase, story and follow-up flows, tested elsewhere)");
        System.out.println();
        System.out.println("### Repetition (same exact situation comes back; ignores the villager's own 8-line memory)");
        System.out.printf("Average effective choices per scenario (1/sum p^2): %.1f%n", sumEff / Math.max(1, scenarios));
        System.out.println("Scenarios by effective choices: <3: " + tally[0] + ", 3-5: " + tally[1] + ", 5-10: " + tally[2]
                + ", 10-20: " + tally[3] + ", 20+: " + tally[4] + "  (under 10 means the typical line has >10% to come back)");
        System.out.println("Scenarios with only one possible reply: " + oneOption + "; with one reply over 50%: " + topOver50);
        System.out.println("Distinct lines that hold >10% in at least one scenario: " + over10Once);
        System.out.println("Lines that hold >10% in at least half the scenarios they appear in (3+ appearances): " + habitual);
        System.out.println();
        System.out.println("### Unused");
        System.out.println("Sampled lines never said in " + n + " scenarios: " + unusedSampled + " of " + sampledLines
                + " (" + (100 * unusedSampled / Math.max(1, sampledLines)) + "%)");
        System.out.println("  ...of those, never even possible in any scenario (probability zero throughout): " + neverEligible);
        if (a.length > 2 && a[2].equals("3")) {
            List<Map.Entry<String, Integer>> es = new ArrayList<>(thin.entrySet());
            es.sort((x, y) -> y.getValue() - x.getValue());
            System.out.println();
            System.out.println("Thinnest situations (under 6 real choices), by what you said and how they feel:");
            for (int i = 0; i < Math.min(60, es.size()); i++) System.out.println("  " + es.get(i).getValue() + "  " + es.get(i).getKey());
        }
        if (a.length > 2 && a[2].equals("2")) {
            System.out.println();
            System.out.println("Lines that were never possible:");
            for (DialogueLine l : unusedList) {
                if (everPositive[l.id] == 0) {
                    System.out.println("  [" + String.join("/", l.topics) + "] " + l.conditions + " " + l.text);
                }
            }
        }
        if (list) {
            Map<String, Integer> byTopic = new TreeMap<>();
            for (DialogueLine l : unusedList) byTopic.merge(String.join("/", l.topics), 1, Integer::sum);
            List<Map.Entry<String, Integer>> es = new ArrayList<>(byTopic.entrySet());
            es.sort((x, y) -> y.getValue() - x.getValue());
            System.out.println();
            System.out.println("Unused by topic (top 25):");
            for (int i = 0; i < Math.min(25, es.size()); i++) System.out.println("  " + es.get(i).getKey() + ": " + es.get(i).getValue());
        }
    }

    static int countPlayer(DialogueBank b) {
        int c = 0;
        for (DialogueLine l : b.lines) if (l.isPlayerLine()) c++;
        return c;
    }
}
