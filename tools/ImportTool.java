import com.pronemod.dialogue.DialogueBank;
import com.pronemod.dialogue.Importer;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Command-line front for com.pronemod.dialogue.Importer (the settings screen uses the same class).
 *   java -cp <classes> ImportTool in.txt out.txt lines.txt import_rules.txt [--loose]
 */
public final class ImportTool {
    public static void main(String[] a) throws Exception {
        DialogueBank bank = DialogueBank.load(Files.newInputStream(Paths.get(a[2])));
        Importer imp = new Importer(bank, Files.newInputStream(Paths.get(a[3])));
        Importer.Result r = imp.convert(Files.readAllLines(Paths.get(a[0])), Paths.get(a[0]).getFileName().toString(),
                a.length > 4 && a[4].equals("--loose"));
        Files.writeString(Paths.get(a[1]), r.text.toString());
        List<String> report = new ArrayList<>();
        DialogueBank mine = new DialogueBank();
        mine.read(new ByteArrayInputStream(r.text.toString().getBytes(StandardCharsets.UTF_8)));
        int ok = DialogueBank.load(Files.newInputStream(Paths.get(a[2]))).merge(mine, a[1], report);
        System.out.println(r.sentences + " sentences: " + r.tagged + " got conditions, " + r.unplaced
                + " had no close topic; " + ok + " pass the game's checks");
        report.forEach(x -> System.out.println(" - " + x));
    }
}
