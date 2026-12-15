package com.pronemod.dialogue;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One line from the line bank (assets/pronemod/dialogue/lines.txt).
 *
 * Player lines ("greet" / "antagonize") have a topic: what the line is about. Villager lines ("reply") list
 * the topics they answer. Both can have conditions that must hold for the line to be used, such as
 * held=meat_cooked or mood=annoyed. "refuse" lines are what an annoyed villager says instead of trading.
 */
public final class DialogueLine {
    public enum Kind { GREET, ANTAGONIZE, GOODBYE, REPLY, REFUSE }

    public final int id;
    public final Kind kind;
    /** Player lines: their one topic. Replies: every topic (or @group, or *) they answer. */
    public final List<String> topics;
    /** key -> any of these values. Different keys must all hold. */
    public final Map<String, Set<String>> conditions;
    public final String text;
    /** Line number in the file, for error messages and the simulator's reports. */
    public final int sourceLine;
    /** Facts that become true once this line is said (sets=story:zombie_door opens a story). */
    public final Map<String, String> sets;
    /**
     * How the line sounds (tone=warm,wry in the bank). A description, not a condition: it never stops a line from being
     * picked. Tools and the importer use it; see TagVocabulary.TONES.
     */
    public Set<String> tones = Collections.emptySet();
    /** The tones as bits (see Intent), worked out the first time they're needed. */
    private int toneMask = -1;

    public int toneMask() {
        if (toneMask < 0) {
            toneMask = Intent.toneBits(tones);
        }
        return toneMask;
    }

    DialogueLine(int id, Kind kind, List<String> topics, Map<String, Set<String>> conditions, String text,
                 int sourceLine, Map<String, String> sets) {
        this.id = id;
        this.kind = kind;
        this.topics = Collections.unmodifiableList(topics);
        this.conditions = Collections.unmodifiableMap(conditions);
        this.text = text;
        this.sourceLine = sourceLine;
        this.sets = Collections.unmodifiableMap(sets);
    }

    public String topic() {
        return topics.isEmpty() ? "" : topics.get(0);
    }

    public boolean isPlayerLine() {
        return kind == Kind.GREET || kind == Kind.ANTAGONIZE || kind == Kind.GOODBYE;
    }

    /** "greet", "antagonize" or "goodbye" for your lines. */
    public String direction() {
        return kind == Kind.GREET ? "greet" : kind == Kind.ANTAGONIZE ? "antagonize" : "goodbye";
    }

    @Override
    public String toString() {
        return "#" + sourceLine + " " + kind + " " + topics + " " + conditions + " \"" + text + "\"";
    }
}
