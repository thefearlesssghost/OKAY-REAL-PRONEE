import com.pronemod.dialogue.*;
import java.io.InputStream;
import java.util.*;

/**
 * Plays scripted conversations through the selector with and without the pending-intent layer, so you can see what
 * it changes. Usage: java IntentDemo [seed]
 */
public class IntentDemo {
    record Step(String dir, String topic) {}

    static int score;

    static String mood() {
        return score >= 3 ? "friendly" : score <= -7 ? "furious" : score <= -3 ? "annoyed" : "neutral";
    }

    static void cost(DialogueLine said) {
        String t = said.topic();
        if (t.equals("threat")) score -= 3;
        else if (t.startsWith("insult") || t.equals("jab") || t.equals("mock_voice") || t.equals("tease_food")
                || t.equals("night_taunt") || t.equals("show_off")) score -= 2;
        else if (t.equals("apology")) score += 2;
        else if (t.equals("compliment") || t.equals("offer_food")) score += 1;
    }

    public static void main(String[] a) throws Exception {
        long seed = a.length > 0 ? Long.parseLong(a[0]) : 11;
        DialogueBank bank;
        try (InputStream in = IntentDemo.class.getResourceAsStream("/assets/pronemod/dialogue/lines.txt")) {
            bank = in != null ? DialogueBank.load(in) : DialogueBank.load(new java.io.FileInputStream(
                    "src/main/resources/assets/pronemod/dialogue/lines.txt"));
        }
        DialogueSelector sel = new DialogueSelector(bank);
        scene(sel, seed, "Rude, then friendly, then an apology", "farmer", "chatty", 0,
                new Step("antagonize", null), new Step("greet", null), new Step("greet", null),
                new Step("greet", "apology"), new Step("greet", null), new Step("goodbye", null));
        scene(sel, seed + 1, "A threat, then trying to carry on", "librarian", "shy", 0,
                new Step("greet", null), new Step("antagonize", "threat"), new Step("greet", null),
                new Step("greet", null), new Step("goodbye", null));
        scene(sel, seed + 2, "Kindness first, then a jab", "cleric", "cheerful", 2,
                new Step("greet", "compliment"), new Step("greet", "offer_food"), new Step("antagonize", null),
                new Step("greet", null));
        scene(sel, seed + 3, "Two insults in a row, nothing said to fix it", "butcher", "grumpy", 0,
                new Step("antagonize", null), new Step("antagonize", null), new Step("greet", null),
                new Step("greet", null));
    }

    static void scene(DialogueSelector sel, long seed, String title, String job, String pers, int start, Step... steps) {
        System.out.println("### " + title + "  (" + job + ", " + pers + ")");
        for (int mode = 0; mode < 2; mode++) {
            Intent intent = mode == 1 ? new Intent() : null;
            System.out.println();
            System.out.println(mode == 1 ? "**With the pending-intent layer**" : "**Before (tags and scoring only)**");
            System.out.println();
            Random rand = new Random(seed);
            ArrayDeque<Integer> mine = new ArrayDeque<>(), theirs = new ArrayDeque<>();
            score = start;
            long now = 1000;
            for (Step st : steps) {
                String dirKey = st.dir;
                Facts f = new Facts().add("job", job).add("age", "adult").add("mood", mood()).add("personality", pers)
                        .add("humor", "sincere").add("held", "none").add("time", "day").add("weather", "clear")
                        .add("last", "none");
                DialogueLine said = null;
                if (st.topic != null) {
                    for (int tries = 0; tries < 200 && (said == null || !said.topic().equals(st.topic)); tries++) {
                        said = sel.pickPlayerLine(f, dirKey, rand, mine, st.topic, intent);
                    }
                } else {
                    said = sel.pickPlayerLine(f, dirKey, rand, mine, null, intent);
                }
                if (said == null) continue;
                cost(said);
                Facts after = f.copy();
                after.get("mood").clear();
                after.add("mood", mood());
                if (intent != null) intent.afterPlayer(said, now);
                DialogueLine reply = sel.pickReply(after, said, rand, theirs, intent);
                if (reply == null) continue;
                if (intent != null) intent.afterReply(reply);
                mine.addLast(said.id);
                theirs.addLast(reply.id);
                System.out.println("- **You** (" + said.topic() + "): " + said.text.replace("{player}", "Steve"));
                System.out.println("  **Them** [" + String.join(",", reply.tones) + ", mood " + mood() + "]: "
                        + reply.text.replace("{player}", "Steve")
                        + (intent != null ? "   `" + intent + "`" : ""));
                now += 100;
            }
        }
        System.out.println();
    }
}
