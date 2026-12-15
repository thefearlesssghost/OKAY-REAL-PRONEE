import com.pronemod.dialogue.*;
import java.io.FileInputStream;
import java.util.*;

/**
 * One conversation played through the whole system: what you say, a reply scored with the pending-intent layer
 * (feel=, tone carry-over), {item}/{job} slots, and the optional second thought (a "beat"). Mood is a small
 * stand-in for the game's. Usage: java FullDemo [seed] [job] [personality]
 */
public class FullDemo {
    record Step(String dir, String topic, String held) {}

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

    static Facts facts(String job, String pers, String held) {
        Facts f = new Facts().add("job", job).add("age", "adult").add("mood", mood()).add("personality", pers)
                .add("humor", "sincere").add("time", "day").add("weather", "clear").add("last", "none");
        if (held.equals("diamond sword")) {
            f.add("held", "sword").add("held", "sword_diamond");
        } else if (held.equals("none")) {
            f.add("held", "none");
        } else {
            f.add("held", held);
        }
        return f;
    }

    public static void main(String[] a) throws Exception {
        long seed = a.length > 0 ? Long.parseLong(a[0]) : 5;
        String job = a.length > 1 ? a[1] : "librarian";
        String pers = a.length > 2 ? a[2] : "shy";
        DialogueBank bank = DialogueBank.load(new FileInputStream("src/main/resources/assets/pronemod/dialogue/lines.txt"));
        DialogueSelector sel = new DialogueSelector(bank);
        Step[] script = {
                new Step("greet", "hello", "none"),
                new Step("antagonize", "insult_brains", "none"),
                new Step("greet", "weather", "diamond sword"),
                new Step("antagonize", "threat", "diamond sword"),
                new Step("greet", "hello", "diamond sword"),
                new Step("greet", "apology", "none"),
                new Step("greet", "weather", "none"),
                new Step("greet", "offer_food", "bread"),
                new Step("greet", "compliment", "bread"),
                new Step("greet", "goodbye", "bread")};
        Random rand = new Random(seed);
        ArrayDeque<Integer> mine = new ArrayDeque<>(), theirs = new ArrayDeque<>();
        Intent intent = new Intent();
        long now = 1000;
        System.out.println("A " + pers + " " + job + ", mood starts neutral.\n");
        for (Step st : script) {
            String dir = st.dir.equals("greet") && st.topic.equals("goodbye") ? "goodbye" : st.dir;
            Facts f = facts(job, pers, st.held);
            DialogueLine said = null;
            for (int i = 0; i < 300 && (said == null || !said.topic().equals(st.topic)); i++) {
                said = sel.pickPlayerLine(f, dir, rand, mine, st.topic, intent);
            }
            if (said == null || !said.topic().equals(st.topic)) continue;
            cost(said);
            intent.afterPlayer(said, now);
            Facts after = facts(job, pers, st.held);
            String feel = intent.replyFeel(said);
            if (feel != null) after.add("feel", feel);
            DialogueLine reply = sel.pickReply(after, said, rand, theirs, intent);
            if (reply == null) continue;
            intent.afterReply(reply);
            mine.addLast(said.id);
            theirs.addLast(reply.id);
            System.out.println("**You:** " + Slots.fill(said.text, after).replace("{player}", "Steve") + "  ");
            String line = Slots.fill(reply.text, after).replace("{player}", "Steve");
            System.out.println("**Villager** _[" + String.join(",", reply.tones) + " | mood " + mood()
                    + " | feel " + (feel == null ? "-" : feel) + "]_: " + line + "  ");
            int chance = feel == null ? 18 : feel.equals("thawing") ? 55 : 42;
            if (rand.nextInt(100) < chance) {
                DialogueLine beat = sel.pickTopic(after.copy(), "beat", rand, theirs);
                if (beat != null && beat.id != reply.id) {
                    theirs.addLast(beat.id);
                    System.out.println("**Villager** _[beat, " + String.join(",", beat.tones) + "]_: "
                            + Slots.fill(beat.text, after).replace("{player}", "Steve") + "  ");
                }
            }
            System.out.println();
            now += 120;
        }
    }
}
