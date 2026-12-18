package com.pronemod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * What a villager thinks of each player, saved with the villager. A score from -10 to 10:
 *
 *    4 and up    friendly
 *   -2 to 3      neutral
 *   -6 to -3     annoyed: won't trade with you
 *   -7 and down  furious: runs away from you
 *
 * Greeting raises it (once a minute), antagonizing lowers it, an apology helps a lot, and hitting a villager
 * (or being seen doing it) lowers it a lot. Grudges fade: a bad score creeps back up by 1 every 2 minutes.
 */
public class VillagerMemory {
    public static final int MAX = 10;
    public static final int FRIENDLY = 4;
    public static final int ANNOYED = -3;
    public static final int FURIOUS = -7;
    /** Ticks for a grudge to fade by one point. */
    public static final long FADE_TICKS = 2400L;
    /** How long "you hit one of us" and "you just shopped here" are remembered. */
    public static final long WITNESS_TICKS = 6000L;
    public static final long SHOPPED_TICKS = 12000L;

    /** One player, as this villager sees them. */
    public static final class Opinion {
        public int score;
        long updated;
        long lastGreetGain = Long.MIN_VALUE / 2;
        long lastApology = Long.MIN_VALUE / 2;
        long shoppedAt = Long.MIN_VALUE / 2;
        long witnessedAt = Long.MIN_VALUE / 2;
        /** How often you've insulted this villager, and been kind to it, over time (saved). */
        public int insults;
        public int kindness;
        /** When neighbours last told it something bad / good about you (saved). */
        long heardBadAt = Long.MIN_VALUE / 2;
        long heardGoodAt = Long.MIN_VALUE / 2;
        /** The held item of the last joke this villager made at you (a running bit), and when (saved). */
        String callback;
        long callbackAt = Long.MIN_VALUE / 2;
        /** The last random event this villager had with you: its category and how it went (saved). */
        String lastEvent;
        String lastOutcome;
        long lastEventAt = Long.MIN_VALUE / 2;
        /**
         * The latest news about you this villager has, first or second hand (saved): "kind:victim:hops:name",
         * e.g. "threat:librarian:1:Steve", and when it happened. See Gossip.
         */
        public String news;
        public long newsAt = Long.MIN_VALUE / 2;
        /** What's left of the last conversation's feelings, for the next one (saved; see Intent.residue). */
        public float grudge;
        public float fright;
        public long feltAt = Long.MIN_VALUE / 2;

        /** A copy of this opinion with another score: how a group sees you (everyone's average) for what it says. */
        public Opinion view(int withScore) {
            Opinion o = new Opinion();
            o.score = withScore;
            o.updated = updated;
            o.lastGreetGain = lastGreetGain;
            o.lastApology = lastApology;
            o.shoppedAt = shoppedAt;
            o.witnessedAt = witnessedAt;
            o.insults = insults;
            o.kindness = kindness;
            o.heardBadAt = heardBadAt;
            o.heardGoodAt = heardGoodAt;
            o.callback = callback;
            o.callbackAt = callbackAt;
            o.lastEvent = lastEvent;
            o.lastOutcome = lastOutcome;
            o.lastEventAt = lastEventAt;
            o.news = news;
            o.newsAt = newsAt;
            o.grudge = grudge;
            o.fright = fright;
            o.feltAt = feltAt;
            return o;
        }

        static final Codec<Opinion> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("score").forGetter(o -> o.score),
                Codec.LONG.fieldOf("updated").forGetter(o -> o.updated),
                Codec.LONG.fieldOf("shopped").forGetter(o -> o.shoppedAt),
                Codec.LONG.fieldOf("witnessed").forGetter(o -> o.witnessedAt),
                Codec.INT.optionalFieldOf("insults", 0).forGetter(o -> o.insults),
                Codec.INT.optionalFieldOf("kindness", 0).forGetter(o -> o.kindness),
                Codec.LONG.optionalFieldOf("heardBad", Long.MIN_VALUE / 2).forGetter(o -> o.heardBadAt),
                Codec.LONG.optionalFieldOf("heardGood", Long.MIN_VALUE / 2).forGetter(o -> o.heardGoodAt),
                Codec.STRING.optionalFieldOf("callback", "").forGetter(o -> o.callback == null ? "" : o.callback),
                Codec.LONG.optionalFieldOf("callbackAt", Long.MIN_VALUE / 2).forGetter(o -> o.callbackAt),
                Codec.STRING.optionalFieldOf("lastEvent", "").forGetter(o -> o.lastEvent == null ? "" : o.lastEvent),
                Codec.STRING.optionalFieldOf("lastOutcome", "").forGetter(o -> o.lastOutcome == null ? "" : o.lastOutcome),
                Codec.LONG.optionalFieldOf("lastEventAt", Long.MIN_VALUE / 2).forGetter(o -> o.lastEventAt),
                Extra.CODEC.optionalFieldOf("extra", new Extra("", Long.MIN_VALUE / 2, 0F, 0F, Long.MIN_VALUE / 2))
                        .forGetter(o -> new Extra(o.news == null ? "" : o.news, o.newsAt, o.grudge, o.fright, o.feltAt))
        ).apply(i, (score, updated, shopped, witnessed, insults, kindness, heardBad, heardGood, callback, callbackAt,
                    lastEvent, lastOutcome, lastEventAt, extra) -> {
            Opinion o = new Opinion();
            o.score = score;
            o.updated = updated;
            o.shoppedAt = shopped;
            o.witnessedAt = witnessed;
            o.insults = insults;
            o.kindness = kindness;
            o.heardBadAt = heardBad;
            o.heardGoodAt = heardGood;
            o.callback = callback.isEmpty() ? null : callback;
            o.callbackAt = callbackAt;
            o.lastEvent = lastEvent.isEmpty() ? null : lastEvent;
            o.lastOutcome = lastOutcome.isEmpty() ? null : lastOutcome;
            o.lastEventAt = lastEventAt;
            o.news = extra.news().isEmpty() ? null : extra.news();
            o.newsAt = extra.newsAt();
            o.grudge = extra.grudge();
            o.fright = extra.fright();
            o.feltAt = extra.feltAt();
            return o;
        }));
    }

    /** Newer saved fields, kept together. */
    record Extra(String news, long newsAt, float grudge, float fright, long feltAt) {
        static final Codec<Extra> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.optionalFieldOf("news", "").forGetter(Extra::news),
                Codec.LONG.optionalFieldOf("newsAt", Long.MIN_VALUE / 2).forGetter(Extra::newsAt),
                Codec.FLOAT.optionalFieldOf("grudge", 0F).forGetter(Extra::grudge),
                Codec.FLOAT.optionalFieldOf("fright", 0F).forGetter(Extra::fright),
                Codec.LONG.optionalFieldOf("feltAt", Long.MIN_VALUE / 2).forGetter(Extra::feltAt)
        ).apply(i, Extra::new));
    }

    /** Opinions by player UUID (as text, so it saves cleanly). */
    private final Map<String, Opinion> opinions = new HashMap<>();

    /** Lines this villager said lately (not saved: it's only to avoid repeats). */
    public final ArrayDeque<Integer> recentLines = new ArrayDeque<>();
    /** World time of the last trade refusal, so clicking repeatedly doesn't flood the chat. */
    public long lastRefusal = Long.MIN_VALUE / 2;
    /** When this villager last shouted for an iron golem (not saved). */
    public long lastHelp = Long.MIN_VALUE / 2;
    /** The conversation going on with each player (not saved: it ends when you walk away anyway). */
    private final Map<String, Conversation> conversations = new HashMap<>();

    /** Ticks without a word before a conversation is over on its own. */
    public static final long CONVERSATION_TICKS = 300L;
    /** A greeting streak is forgotten after this long without another greeting. */
    public static final long AWKWARD_FORGET = 1200L;

    /** Neutral, but close to an edge: "warm" (nearly friendly), "cool" (nearly annoyed), or null. */
    public static String lean(int score) {
        if (!mood(score).equals("neutral")) {
            return null;
        }
        return score >= FRIENDLY - 2 ? "warm" : score <= ANNOYED + 2 ? "cool" : null;
    }

    /** One conversation with one player. */
    public static final class Conversation {
        public long lastAt = Long.MIN_VALUE / 2;
        /** Exchanges so far (greet / antagonize / follow-up). */
        public int exchanges;
        /** "greet" or "antagonize": the last thing you said. */
        public String last;
        /** A story they just told you, open for follow-up questions until storyUntil. */
        public String story;
        public long storyUntil = Long.MIN_VALUE / 2;
        /** A question they just put to you (a Questions kind) and until when your answer still counts. */
        public String asked;
        public long askedUntil = Long.MIN_VALUE / 2;
        public int followUps;
        /** You can say goodbye until then (a minute and a half to two minutes after the conversation began). */
        public long goodbyeUntil = Long.MIN_VALUE / 2;
        /** They ended it: until then, they won't talk to you. */
        public long ignoreUntil = Long.MIN_VALUE / 2;
        /** Greetings in a row (no insult or goodbye between), across conversations; it gets weird after a few. */
        public int greetStreak;
        public long greetStreakAt = Long.MIN_VALUE / 2;
        /** What's still pending between you (a grievance, fear, an unanswered question); it fades by itself. */
        public final com.pronemod.dialogue.Intent intent = new com.pronemod.dialogue.Intent();

        /** "mild" from the 4th greeting in a row, "very" from the 6th, or null. Forgotten after a minute. */
        public String awkward(long now) {
            if (now - greetStreakAt > AWKWARD_FORGET) {
                greetStreak = 0;
            }
            return greetStreak >= 5 ? "very" : greetStreak >= 3 ? "mild" : null;
        }

        /** Takes over another conversation's state, so a whole group is in the same conversation. */
        public void copyFrom(Conversation c) {
            lastAt = c.lastAt;
            exchanges = c.exchanges;
            last = c.last;
            story = c.story;
            asked = c.asked;
            askedUntil = c.askedUntil;
            storyUntil = c.storyUntil;
            followUps = c.followUps;
            goodbyeUntil = c.goodbyeUntil;
            ignoreUntil = c.ignoreUntil;
            greetStreak = c.greetStreak;
            greetStreakAt = c.greetStreakAt;
            intent.copyFrom(c.intent);
        }

        public boolean active(long now) {
            return exchanges > 0 && now - lastAt < CONVERSATION_TICKS && now >= ignoreUntil;
        }

        public boolean ignoring(long now) {
            return now < ignoreUntil;
        }

        private long lastIgnored = Long.MIN_VALUE / 2;

        /** Whether they already brushed you off during this same silence (and notes that they're doing it now). */
        public boolean ignoredAgain(long now) {
            boolean again = now - lastIgnored < 400L;
            lastIgnored = now;
            return again;
        }

        public void end() {
            exchanges = 0;
            last = null;
            story = null;
            followUps = 0;
            asked = null;
        }

        /** They asked you something (or didn't): your next line can answer it for the next half minute. */
        public void ask(com.pronemod.dialogue.DialogueLine line, long now) {
            asked = com.pronemod.dialogue.Questions.kind(line);
            askedUntil = now + 600L;
        }
    }

    public Conversation conversation(Player player, long now) {
        Conversation c = conversations.computeIfAbsent(player.getStringUUID(), k -> new Conversation());
        if (c.exchanges > 0 && now - c.lastAt >= CONVERSATION_TICKS) {
            c.end();
        }
        return c;
    }

    // ---- personality: picked from the villager's UUID, so it never changes and needs no saving ----

    public static final String[] PERSONALITIES = {"cheerful", "grumpy", "shy", "chatty", "proud"};

    public static String personality(Villager villager) {
        long bits = villager.getUUID().getMostSignificantBits() ^ villager.getUUID().getLeastSignificantBits();
        int roll = (int) Math.floorMod(bits, 100L);
        return roll < 25 ? "cheerful" : roll < 45 ? "grumpy" : roll < 60 ? "shy" : roll < 80 ? "chatty" : "proud";
    }

    /**
     * Whether this villager has a dry sense of humor. A separate trait from personality (it never changes either),
     * so the sarcastic lines only ever come from the villagers who are wits. About one in four, more often among
     * the grumpy and the proud, rarely the shy.
     */
    public static boolean humorous(Villager villager) {
        if (villager instanceof ShadyVillager) {
            return true; // the dealer is always a wit
        }
        long bits = villager.getUUID().getMostSignificantBits() * 0x9E3779B97F4A7C15L
                ^ villager.getUUID().getLeastSignificantBits();
        int roll = (int) Math.floorMod(Long.rotateLeft(bits, 23) ^ (bits >>> 11), 100L);
        int chance = switch (personality(villager)) {
            case "grumpy" -> 40;
            case "proud" -> 30;
            case "chatty" -> 25;
            case "cheerful" -> 15;
            default -> 8;
        };
        return roll < chance;
    }

    /** Ticks an event is remembered for (two days), and the shortest wait before they bring it up. */
    public static final long EVENT_MEMORY_TICKS = 48000L;

    /** This villager remembers how a random event went with you: "requests", "helped". */
    public static void noteEvent(Villager villager, Player player, long now, String category, String outcome) {
        Opinion o = get(villager).opinion(player, now);
        o.lastEvent = category;
        o.lastOutcome = outcome;
        o.lastEventAt = now;
    }

    /** The category of a recent event worth bringing up, or null. */
    public static String pastEvent(Opinion o, long now) {
        return o.lastEvent != null && o.lastOutcome != null && now - o.lastEventAt >= 600L
                && now - o.lastEventAt < EVENT_MEMORY_TICKS ? o.lastEvent : null;
    }

    public static String pastOutcome(Opinion o) {
        return o.lastOutcome;
    }

    /** They've brought it up: it's said. */
    public static void eventBroughtUp(Opinion o) {
        o.lastEvent = null;
        o.lastOutcome = null;
    }

    /** How many exchanges they'll put up with before ending the conversation. */
    public static int patience(String personality, String mood) {
        int p = switch (personality) {
            case "chatty" -> 9;
            case "cheerful" -> 7;
            case "proud" -> 5;
            case "grumpy" -> 4;
            default -> 3;
        };
        if (mood.equals("friendly")) {
            p += 2;
        } else if (mood.equals("annoyed")) {
            p = Math.max(2, p - 2);
        }
        return p;
    }

    /** How much an insult hurts, by personality. */
    public static int insultCost(String personality) {
        return switch (personality) {
            case "proud" -> -3;
            case "cheerful" -> -1;
            default -> -2;
        };
    }

    static final Codec<VillagerMemory> CODEC = Codec.unboundedMap(Codec.STRING, Opinion.CODEC).xmap(map -> {
        VillagerMemory m = new VillagerMemory();
        m.opinions.putAll(map);
        return m;
    }, m -> new HashMap<>(m.opinions));

    public static AttachmentType<VillagerMemory> TYPE;

    static void register() {
        TYPE = AttachmentRegistry.<VillagerMemory>builder()
                .persistent(CODEC)
                .initializer(VillagerMemory::new)
                .buildAndRegister(ResourceLocation.fromNamespaceAndPath(ProneMod.MOD_ID, "villager_memory"));
    }

    public static VillagerMemory get(Villager villager) {
        return villager.getAttachedOrCreate(TYPE);
    }

    /** The opinion held of a player by UUID, or null if they've never met (or heard of) them. */
    public Opinion opinionOf(String uuid) {
        return opinions.get(uuid);
    }

    /** Every player this villager has an opinion of, by UUID. */
    public Map<String, Opinion> opinions() {
        return java.util.Collections.unmodifiableMap(opinions);
    }

    /** As {@link #opinion(Player, long)}, by UUID (for news about someone who isn't here). */
    public Opinion opinionOf(String uuid, long now) {
        Opinion o = opinions.get(uuid);
        if (o == null) {
            o = new Opinion();
            o.updated = now;
            opinions.put(uuid, o);
        }
        return o;
    }

    public boolean knows(Player player) {
        return opinions.containsKey(player.getStringUUID());
    }

    /** This villager's opinion of the player (made on first meeting), with any grudge faded to now. */
    public Opinion opinion(Player player, long now) {
        Opinion o = opinions.get(player.getStringUUID());
        if (o == null) {
            o = new Opinion();
            o.updated = now;
            opinions.put(player.getStringUUID(), o);
        }
        if (o.score < 0 && now > o.updated) {
            int fade = (int) Math.min(-o.score, (now - o.updated) / FADE_TICKS);
            o.score += fade;
            o.updated += fade * FADE_TICKS;
        } else {
            o.updated = now;
        }
        if (o.score >= 0) {
            o.updated = now;
        }
        return o;
    }

    /** The mood for a score: friendly, neutral, annoyed or furious. */
    public static String mood(int score) {
        if (score >= FRIENDLY) {
            return "friendly";
        }
        if (score <= FURIOUS) {
            return "furious";
        }
        return score <= ANNOYED ? "annoyed" : "neutral";
    }

    /** The mood toward a player right now, without creating a record for them. */
    public String moodToward(Player player, long now) {
        return knows(player) ? mood(opinion(player, now).score) : "neutral";
    }

    public static void change(Opinion o, int by) {
        o.score = Math.max(-MAX, Math.min(MAX, o.score + by));
    }

    /**
     * A greeting raises the score, but only once a minute (no farming friendship by spamming the key).
     * Cheerful villagers warm up twice as fast, grumpy ones half as fast.
     */
    public static void greeted(Opinion o, long now, String personality) {
        long wait = personality.equals("cheerful") ? 600L : personality.equals("grumpy") ? 2400L : 1200L;
        if (now - o.lastGreetGain >= wait) {
            change(o, 1);
            o.kindness++;
            o.lastGreetGain = now;
        }
    }

    /** An apology is worth a lot, once every couple of minutes. Grumpy villagers forgive less. */
    public static void apologized(Opinion o, long now, String personality) {
        if (now - o.lastApology >= 2400L) {
            change(o, personality.equals("grumpy") ? 2 : personality.equals("cheerful") ? 4 : 3);
            o.lastApology = now;
        }
    }

    public static void shopped(Opinion o, long now) {
        o.shoppedAt = now;
    }

    public static boolean shoppedRecently(Opinion o, long now) {
        return now - o.shoppedAt < SHOPPED_TICKS;
    }

    /** How long neighbours' gossip about you is remembered. */
    public static final long GOSSIP_TICKS = 12000L;

    /** You're known for insulting this villager (3 times or more, ever). */
    public static boolean rude(Opinion o) {
        return o.insults >= 3;
    }

    /** A regular: kind to this villager 8 times or more. */
    public static boolean regular(Opinion o) {
        return o.kindness >= 8;
    }

    public static boolean heardBad(Opinion o, long now) {
        return now - o.heardBadAt < GOSSIP_TICKS;
    }

    public static boolean heardGood(Opinion o, long now) {
        return now - o.heardGoodAt < GOSSIP_TICKS;
    }

    public static void gossip(Opinion o, long now, boolean bad) {
        if (bad) {
            o.heardBadAt = now;
        } else {
            o.heardGoodAt = now;
        }
    }

    public static void witnessed(Opinion o, long now) {
        o.witnessedAt = now;
    }

    public static boolean witnessedRecently(Opinion o, long now) {
        return now - o.witnessedAt < WITNESS_TICKS;
    }

    public void remember(int lineId) {
        recentLines.addLast(lineId);
        while (recentLines.size() > 8) {
            recentLines.removeFirst();
        }
    }
}
