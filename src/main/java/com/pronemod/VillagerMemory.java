package com.pronemod;

import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraftforge.common.IExtendedEntityProperties;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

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
public class VillagerMemory implements IExtendedEntityProperties {
    public static final String KEY = "pronemod_chat";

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
    }

    private final Map<UUID, Opinion> opinions = new HashMap<UUID, Opinion>();

    /** Lines this villager said lately (not saved: it's only to avoid repeats). */
    public final ArrayDeque<Integer> recentLines = new ArrayDeque<Integer>();
    /** Whether the "run from players I'm furious with" AI has been added to this villager. */
    public boolean fleeTaskAdded;
    /** World time of the last trade refusal, so clicking repeatedly doesn't flood the chat. */
    public long lastRefusal = Long.MIN_VALUE / 2;

    public static VillagerMemory get(EntityVillager villager) {
        return (VillagerMemory) villager.getExtendedProperties(KEY);
    }

    public boolean knows(EntityPlayer player) {
        return opinions.containsKey(player.getUniqueID());
    }

    /** This villager's opinion of the player (made on first meeting), with any grudge faded to now. */
    public Opinion opinion(EntityPlayer player, long now) {
        Opinion o = opinions.get(player.getUniqueID());
        if (o == null) {
            o = new Opinion();
            o.updated = now;
            opinions.put(player.getUniqueID(), o);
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
    public String moodToward(EntityPlayer player, long now) {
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

    // ---- saving ---------------------------------------------------------------------------------

    @Override
    public void saveNBTData(NBTTagCompound compound) {
        NBTTagList list = new NBTTagList();
        for (Map.Entry<UUID, Opinion> e : opinions.entrySet()) {
            Opinion o = e.getValue();
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("Most", e.getKey().getMostSignificantBits());
            tag.setLong("Least", e.getKey().getLeastSignificantBits());
            tag.setInteger("Score", o.score);
            tag.setLong("Updated", o.updated);
            tag.setLong("Shopped", o.shoppedAt);
            tag.setLong("Witnessed", o.witnessedAt);
            list.appendTag(tag);
        }
        NBTTagCompound mine = new NBTTagCompound();
        mine.setTag("Opinions", list);
        compound.setTag(KEY, mine);
    }

    @Override
    public void loadNBTData(NBTTagCompound compound) {
        opinions.clear();
        NBTTagList list = compound.getCompoundTag(KEY).getTagList("Opinions", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            Opinion o = new Opinion();
            o.score = tag.getInteger("Score");
            o.updated = tag.getLong("Updated");
            o.shoppedAt = tag.getLong("Shopped");
            o.witnessedAt = tag.getLong("Witnessed");
            opinions.put(new UUID(tag.getLong("Most"), tag.getLong("Least")), o);
        }
    }

    @Override
    public void init(Entity entity, World world) {
    }
}
