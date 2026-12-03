package com.pronemod;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.slf4j.Logger;

/**
 * The Shady Villager's own lines (intro, nudges, deal talk), from shady_lines.txt: "kind | text".
 * What he says when you greet or antagonize him lives in the main lines.txt (job=shady).
 */
public final class ShadyDialogue {
    private static final Map<String, List<String>> LINES = new HashMap<>();
    private static final Map<String, Integer> LAST = new HashMap<>();
    private static final Random RAND = new Random();

    private ShadyDialogue() {
    }

    public static void load(Logger log) {
        LINES.clear();
        try (InputStream in = ShadyDialogue.class.getResourceAsStream("/assets/pronemod/dialogue/shady_lines.txt")) {
            if (in == null) {
                log.error("Couldn't find shady_lines.txt");
                return;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String row;
            int count = 0;
            while ((row = r.readLine()) != null) {
                row = row.trim();
                if (row.isEmpty() || row.startsWith("#")) {
                    continue;
                }
                int bar = row.indexOf('|');
                if (bar < 0) {
                    continue;
                }
                LINES.computeIfAbsent(row.substring(0, bar).trim(), k -> new ArrayList<>())
                        .add(row.substring(bar + 1).trim());
                count++;
            }
            log.info("Loaded " + count + " shady villager lines");
        } catch (Exception e) {
            log.error("Couldn't read shady_lines.txt", e);
        }
    }

    /** A random line of this kind (never the same one twice running), with {player} filled in. */
    public static String pick(String kind, String player) {
        return choose(kind, player);
    }

    /**
     * A line in this dealer type's own voice (kind_type in shady_lines.txt) three times in four, when he has one;
     * otherwise a general line. "smooth" is the general voice.
     */
    public static String pick(String kind, String type, String player) {
        if (!type.equals("smooth")) {
            List<String> typed = LINES.get(kind + "_" + type);
            if (typed != null && !typed.isEmpty() && RAND.nextInt(100) < 75) {
                return choose(kind + "_" + type, player);
            }
        }
        return choose(kind, player);
    }

    private static String choose(String key, String player) {
        List<String> list = LINES.get(key);
        if (list == null || list.isEmpty()) {
            return "...";
        }
        int i = RAND.nextInt(list.size());
        Integer last = LAST.get(key);
        if (list.size() > 1 && last != null && last == i) {
            i = (i + 1) % list.size();
        }
        LAST.put(key, i);
        return list.get(i).replace("{player}", player);
    }
}
