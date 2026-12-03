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

        static final Codec<Opinion> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("score").forGetter(o -> o.score),
                Codec.LONG.fieldOf("updated").forGetter(o -> o.updated),
                Codec.LONG.fieldOf("shopped").forGetter(o -> o.shoppedAt),
                Codec.LONG.fieldOf("witnessed").forGetter(o -> o.witnessedAt)
        ).apply(i, (score, updated, shopped, witnessed) -> {
            Opinion o = new Opinion();
            o.score = score;
            o.updated = updated;
            o.shoppedAt = shopped;
            o.witnessedAt = witnessed;
            return o;
        }));
    }

    /** Opinions by player UUID (as text, so it saves cleanly). */
    private final Map<String, Opinion> opinions = new HashMap<>();

    /** Lines this villager said lately (not saved: it's only to avoid repeats). */
    public final ArrayDeque<Integer> recentLines = new ArrayDeque<>();
    /** World time of the last trade refusal, so clicking repeatedly doesn't flood the chat. */
    public long lastRefusal = Long.MIN_VALUE / 2;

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

    /** A greeting raises the score, but only once a minute (no farming friendship by spamming the key). */
    public static void greeted(Opinion o, long now) {
        if (now - o.lastGreetGain >= 1200L) {
            change(o, 1);
            o.lastGreetGain = now;
        }
    }

    /** An apology is worth a lot, once every couple of minutes. */
    public static void apologized(Opinion o, long now) {
        if (now - o.lastApology >= 2400L) {
            change(o, 3);
            o.lastApology = now;
        }
    }

    public static void shopped(Opinion o, long now) {
        o.shoppedAt = now;
    }

    public static boolean shoppedRecently(Opinion o, long now) {
        return now - o.shoppedAt < SHOPPED_TICKS;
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
