package com.pronemod;

import com.pronemod.dialogue.DialogueBank;
import com.pronemod.dialogue.Importer;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The settings screen's Import button: plain-sentence .txt files (from config/pronemod/import/ or dropped onto the
 * screen) become tagged rows in config/pronemod/dialogue/imported_<name>.txt, then the dialogue reloads.
 */
public final class DialogueImport {
    private DialogueImport() {
    }

    public static Path importDir() {
        return VillagerChat.customDir().getParent().resolve("import");
    }

    /** Imports the given files, or every .txt in the import folder when none are given. Returns a one-line summary. */
    public static String run(List<Path> files) {
        try {
            if (files == null || files.isEmpty()) {
                Files.createDirectories(importDir());
                files = new ArrayList<Path>();
                try (var stream = Files.newDirectoryStream(importDir(), "*.txt")) {
                    for (Path p : stream) {
                        files.add(p);
                    }
                }
                Collections.sort(files);
            }
            List<Path> texts = new ArrayList<Path>();
            for (Path p : files) {
                if (p.getFileName().toString().toLowerCase().endsWith(".txt")) {
                    texts.add(p);
                }
            }
            if (texts.isEmpty()) {
                return "none|" + importDir();
            }
            DialogueBank bank = new DialogueBank();
            for (String res : new String[] {"lines.txt", "events.txt"}) {
                try (InputStream in = DialogueImport.class.getResourceAsStream("/assets/pronemod/dialogue/" + res)) {
                    if (in != null) {
                        bank.read(in);
                    }
                }
            }
            Importer importer;
            try (InputStream rules = DialogueImport.class.getResourceAsStream("/assets/pronemod/dialogue/import_rules.txt")) {
                importer = new Importer(bank, rules);
            }
            Files.createDirectories(VillagerChat.customDir());
            int sentences = 0;
            int tagged = 0;
            for (Path p : texts) {
                String base = p.getFileName().toString().replaceAll("(?i)\\.txt$", "").replaceAll("[^A-Za-z0-9_-]", "_");
                Importer.Result r = importer.convert(Files.readAllLines(p, StandardCharsets.UTF_8),
                        p.getFileName().toString(), false);
                if (r.sentences == 0) {
                    continue;
                }
                Files.writeString(VillagerChat.customDir().resolve("imported_" + base + ".txt"), r.text.toString());
                sentences += r.sentences;
                tagged += r.tagged;
            }
            ProneConfig.get().customDialogue = true;
            VillagerChat.load(ProneMod.LOG);
            return "ok|" + sentences + "|" + tagged + "|" + texts.size();
        } catch (IOException | RuntimeException e) {
            ProneMod.LOG.warn("Dialogue import failed", e);
            return "error|" + e.getMessage();
        }
    }
}
