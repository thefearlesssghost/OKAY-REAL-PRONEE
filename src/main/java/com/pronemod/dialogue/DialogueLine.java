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
    public enum Kind { GREET, ANTAGONIZE, REPLY, REFUSE }

    public final int id;
    public final Kind kind;
    /** Player lines: their one topic. Replies: every topic (or @group, or *) they answer. */
    public final List<String> topics;
    /** key -> any of these values. Different keys must all hold. */
    public final Map<String, Set<String>> conditions;
    public final String text;
    /** Line number in the file, for error messages and the simulator's reports. */
    public final int sourceLine;

    DialogueLine(int id, Kind kind, List<String> topics, Map<String, Set<String>> conditions, String text,
                 int sourceLine) {
        this.id = id;
        this.kind = kind;
        this.topics = Collections.unmodifiableList(topics);
        this.conditions = Collections.unmodifiableMap(conditions);
        this.text = text;
        this.sourceLine = sourceLine;
    }

    public String topic() {
        return topics.isEmpty() ? "" : topics.get(0);
    }

    public boolean isPlayerLine() {
        return kind == Kind.GREET || kind == Kind.ANTAGONIZE;
    }

    @Override
    public String toString() {
        return "#" + sourceLine + " " + kind + " " + topics + " " + conditions + " \"" + text + "\"";
    }
}
