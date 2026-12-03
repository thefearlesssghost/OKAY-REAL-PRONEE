package com.pronemod.dialogue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A player's own dialogue: every *.txt file in config/pronemod/dialogue/, read after the built-in bank. A file can
 * hold line rows, "topics" rows and "scenario" rows, in the same format as the built-in files, so a pack is just a
 * text file. Anything wrong is reported by file and line and skipped; a bad file never stops the game from loading.
 */
public final class CustomBank {
    public static final long MAX_FILE_BYTES = 1_000_000L;
    public static final int MAX_FILES = 32;

    public int files;
    public int lines;
    public int scenarios;
    public final List<String> report = new ArrayList<String>();

    /** Loads every file in dir into the given banks (scenarios may be null when the built-in ones failed). */
    public static CustomBank load(Path dir, DialogueBank bank, ScenarioBank scenarioBank) {
        CustomBank out = new CustomBank();
        if (dir == null || !Files.isDirectory(dir)) {
            return out;
        }
        List<Path> found = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.txt")) {
            for (Path p : stream) {
                found.add(p);
            }
        } catch (IOException e) {
            out.report.add("couldn't list " + dir + ": " + e.getMessage());
            return out;
        }
        Collections.sort(found);
        for (Path file : found) {
            if (out.files >= MAX_FILES) {
                out.report.add("only the first " + MAX_FILES + " files are read; skipped " + file.getFileName());
                continue;
            }
            try {
                out.read(file, bank, scenarioBank);
            } catch (IOException | RuntimeException e) {
                out.report.add(file.getFileName() + ": couldn't be read (" + e.getMessage() + ")");
            }
        }
        return out;
    }

    private void read(Path file, DialogueBank bank, ScenarioBank scenarioBank) throws IOException {
        String name = file.getFileName().toString();
        if (Files.size(file) > MAX_FILE_BYTES) {
            report.add(name + ": bigger than " + MAX_FILE_BYTES / 1000 + " KB, skipped");
            return;
        }
        // Rows keep their line numbers: the scenario rows go to the scenario reader, the rest to the line reader.
        StringBuilder lineRows = new StringBuilder();
        StringBuilder scenarioRows = new StringBuilder();
        for (String row : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            boolean scenario = row.trim().startsWith("scenario");
            lineRows.append(scenario ? "" : row).append('\n');
            scenarioRows.append(scenario ? row : "").append('\n');
        }
        DialogueBank mine = new DialogueBank();
        mine.read(new ByteArrayInputStream(lineRows.toString().getBytes(StandardCharsets.UTF_8)));
        lines += bank.merge(mine, name, report);
        if (scenarioBank != null && scenarioRows.toString().trim().length() > 0) {
            int before = scenarioBank.scenarios.size();
            int errorsBefore = scenarioBank.errors.size();
            scenarioBank.read(new ByteArrayInputStream(scenarioRows.toString().getBytes(StandardCharsets.UTF_8)));
            for (int i = errorsBefore; i < scenarioBank.errors.size(); i++) {
                report.add(name + ", line " + scenarioBank.errors.get(i));
            }
            scenarios += scenarioBank.scenarios.size() - before;
        }
        files++;
    }
}
