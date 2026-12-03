import com.pronemod.dialogue.DialogueBank;
import com.pronemod.dialogue.DialogueLine;
import com.pronemod.dialogue.DialogueSelector;
import com.pronemod.dialogue.Facts;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Random;

/**
 * Prints a few example conversations with the current picker settings, to read how it feels.
 *
 *   java -cp build/sim DialogueSamples src/main/resources/assets/pronemod/dialogue/lines.txt
 */
public final class DialogueSamples {
    public static void main(String[] args) throws IOException {
        DialogueBank bank = DialogueBank.load(new FileInputStream(args[0]));
        DialogueSelector sel = new DialogueSelector(bank);
        Random rand = new Random(7);
        scene(sel, rand, "Librarian, neutral, you're holding a book (6 greets)",
                facts("librarian", "neutral", "book", "clear"), "greet", 6);
        scene(sel, rand, "Weaponsmith, friendly, you're holding a diamond sword (3 greets, 3 insults)",
                facts("weaponsmith", "friendly", "sword", "clear").add("held", "sword_diamond"), "both", 6);
        scene(sel, rand, "Nitwit, annoyed, nothing in hand (6 insults)", facts("nitwit", "annoyed", "none", "clear"), "antagonize",
                6);
        scene(sel, rand, "Fisherman, neutral, raining, you're soaked (6 greets)",
                facts("fisherman", "neutral", "none", "rain").add("state", "wet"), "greet", 6);
        scene(sel, rand, "Farmer, furious (4 of anything)", facts("farmer", "furious", "none", "clear"), "both", 4);
    }

    static Facts facts(String job, String mood, String held, String weather) {
        return new Facts().add("job", job).add("age", "adult").add("mood", mood).add("held", held)
                .add("time", "day").add("weather", weather);
    }

    static void scene(DialogueSelector sel, Random rand, String title, Facts f, String dir, int n) {
        System.out.println("### " + title);
        System.out.println();
        ArrayDeque<Integer> villager = new ArrayDeque<Integer>();
        ArrayDeque<Integer> player = new ArrayDeque<Integer>();
        for (int i = 0; i < n; i++) {
            String d = dir.equals("both") ? (i < n / 2 ? "greet" : "antagonize") : dir;
            DialogueLine said = sel.pickPlayerLine(f, d, rand, player);
            DialogueLine reply = sel.pickReply(f, said, rand, villager);
            push(player, said.id);
            push(villager, reply.id);
            System.out.println("- **You:** " + said.text.replace("{player}", "Steve") + "  ");
            System.out.println("  **Them:** " + reply.text.replace("{player}", "Steve"));
        }
        System.out.println();
    }

    static void push(ArrayDeque<Integer> d, int id) {
        d.addLast(id);
        while (d.size() > 8) {
            d.removeFirst();
        }
    }
}
