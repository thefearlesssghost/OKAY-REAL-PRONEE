package com.pronemod;

import com.pronemod.dialogue.DialogueBank;
import com.pronemod.dialogue.DialogueLine;
import com.pronemod.dialogue.DialogueSelector;
import com.pronemod.dialogue.Facts;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Strider;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Greet, Antagonize and Goodbye. Look at a villager and press Greet (G) or Antagonize (H): you say a line that fits what
 * you're doing (in chat, to everyone nearby), and a moment later the villager answers what you said, in a way
 * that fits how they feel about you. Server side; the lines and the picking are in the dialogue package.
 */
public class VillagerChat {
    /** How far away (blocks) you can talk to a villager, and how far away others hear it. */
    public static final double TALK_RANGE = 8.0D;
    /** Ticks between conversations for one player, and before the villager answers. */
    public static final int COOLDOWN = 30;
    public static final int REPLY_DELAY = 25;
    /** How close a player a villager is furious with has to be before it runs. */
    public static final double FLEE_RANGE = 12.0D;

    private static DialogueSelector selector;
    private static final Random RAND = new Random();
    private static final List<Pending> pending = new ArrayList<>();
    /** Per player: when they last talked, and the lines they said lately. */
    private static final Map<UUID, Long> lastTalk = new HashMap<>();
    private static final Map<UUID, ArrayDeque<Integer>> playerLines = new HashMap<>();

    /** Villagers nodding along as they answer: who, how far into it, how many nods, and where the head started. */
    private static final class Nod {
        final Villager villager;
        final int nods;
        final float base;
        int tick;

        Nod(Villager villager, int nods) {
            this.villager = villager;
            this.nods = nods;
            this.base = villager.getXRot();
        }
    }

    private static final List<Nod> nodding = new ArrayList<>();
    private static final int NOD_CYCLE = 8;

    /** Friendly villagers nod twice as they answer, neutral ones once. Annoyed ones already shake their heads. */
    private static void startNod(Villager v, String mood, boolean antagonized) {
        if (!ProneConfig.get().nod || ProneConfig.get().reduceMotion || antagonized || mood.equals("annoyed")
                || mood.equals("furious")) {
            return;
        }
        nodding.removeIf(n -> n.villager == v);
        nodding.add(new Nod(v, mood.equals("friendly") ? 2 : 1));
    }

    private static void tickNods() {
        Iterator<Nod> it = nodding.iterator();
        while (it.hasNext()) {
            Nod n = it.next();
            if (!n.villager.isAlive() || n.villager.isRemoved() || n.tick >= n.nods * NOD_CYCLE) {
                it.remove();
                continue;
            }
            // a smooth dip and return, once per cycle (head pitch is "down" when positive)
            float dip = (float) Math.sin(Math.PI * (n.tick % NOD_CYCLE) / NOD_CYCLE);
            n.villager.setXRot(n.base + 24.0F * dip);
            n.tick++;
        }
    }

    /** When each group's last queued line will be done, so its members speak one at a time, never over each other. */
    private static final Map<UUID, Long> freeAt = new HashMap<>();

    /**
     * Queues a line. A group's lines are lined up in the order they were queued, each starting after the one before
     * has been on screen long enough to read, plus a beat.
     */
    private static void queue(Pending p) {
        List<Villager> party = VillagerGroups.liveParty(p.villager);
        UUID key = party.size() > 1 ? GroupRule.lead(party).getUUID() : p.villager.getUUID();
        long now = p.villager.level().getGameTime();
        long start = Math.max(now + p.ticks, freeAt.getOrDefault(key, 0L) + 10L);
        p.ticks = (int) (start - now);
        // the next line waits until this one has been up long enough to read
        freeAt.put(key, start + 12L + p.text.length() * 2L / 3L);
        if (freeAt.size() > 300) {
            freeAt.values().removeIf(t -> t < now);
        }
        pending.add(p);
    }

    /** Where each villager was headed before you stopped it to talk, so it carries on afterwards. */
    private record Resume(Villager villager, Vec3 goal, long after) {
    }

    private static final Map<UUID, Resume> resumes = new HashMap<>();

    /** Stops a walking villager for a chat (remembering where it was going). */
    private static void halt(Villager m, long now) {
        if (m instanceof ShadyVillager) {
            m.getNavigation().stop();
            return;
        }
        if (com.pronemod.routes.VillagerRoutes.pause(m, now)) {
            // walking a route: the route system picks it back up after the talk
            m.getNavigation().stop();
            m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            return;
        }
        Resume old = resumes.get(m.getUUID());
        Vec3 goal = old != null ? old.goal() : null;
        if (goal == null) {
            goal = m.getBrain().getMemory(MemoryModuleType.WALK_TARGET)
                    .map(w -> w.getTarget().currentPosition()).orElse(null);
        }
        if (goal != null) {
            resumes.put(m.getUUID(), new Resume(m, goal, now + 120L));
        }
        m.getNavigation().stop();
        m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }

    /** Villagers who finished talking pick their walk back up. */
    private static void resumeWalks(long now) {
        Iterator<Resume> it = resumes.values().iterator();
        while (it.hasNext()) {
            Resume r = it.next();
            Villager v = r.villager();
            if (!v.isAlive() || v.isRemoved() || now > r.after() + 2400L) {
                it.remove();
            } else if (now >= r.after() && !holding.containsKey(v.getUUID())) {
                it.remove();
                if (v.getBrain().getMemory(MemoryModuleType.WALK_TARGET).isEmpty() && !v.isSleeping()) {
                    v.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(r.goal(), 0.45F, 1));
                }
            }
        }
    }

    /** A villager about to answer. */
    private static final class Pending {
        final Villager villager;
        final ServerPlayer player;
        final String text;
        final String mood;
        final boolean antagonized;
        /** Said among themselves (you only overhear it): softer, shorter range, nobody turns to you. */
        boolean overheard;
        int ticks;

        Pending(Villager villager, ServerPlayer player, String text, String mood, boolean antagonized, int delay) {
            this.villager = villager;
            this.player = player;
            this.text = text;
            this.mood = mood;
            this.antagonized = antagonized;
            this.ticks = delay;
        }

        Pending overheard() {
            this.overheard = true;
            return this;
        }
    }

    private static com.pronemod.dialogue.ScenarioBank scenarioBank;

    /** The random-event scenarios (null if they couldn't be read: only the three basic events run). */
    public static com.pronemod.dialogue.ScenarioBank scenarios() {
        return scenarioBank;
    }

    /** What the last load made of the player's own files (null when that's switched off). */
    private static com.pronemod.dialogue.CustomBank lastCustomReport;

    public static com.pronemod.dialogue.CustomBank customReport() {
        return lastCustomReport;
    }

    /** config/pronemod/dialogue/: drop *.txt files here to add your own lines, topics and scenarios. */
    public static java.nio.file.Path customDir() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("pronemod").resolve("dialogue");
    }

    /** Reads assets/pronemod/dialogue/lines.txt (and events.txt, scenarios.txt) from the mod jar. */
    public static void load(Logger log) {
        scenarioBank = null;
        try (InputStream in = VillagerChat.class.getResourceAsStream("/assets/pronemod/dialogue/lines.txt")) {
            if (in == null) {
                log.error("Couldn't find the villager dialogue lines; Greet and Antagonize are off");
                return;
            }
            DialogueBank bank = DialogueBank.load(in);
            try (InputStream ev = VillagerChat.class.getResourceAsStream("/assets/pronemod/dialogue/events.txt")) {
                if (ev != null) {
                    bank.read(ev);
                }
            }
            try (InputStream sc = VillagerChat.class.getResourceAsStream("/assets/pronemod/dialogue/scenarios.txt")) {
                if (sc != null) {
                    scenarioBank = com.pronemod.dialogue.ScenarioBank.load(sc);
                    for (String error : scenarioBank.errors) {
                        log.warn("Event scenarios, line " + error);
                    }
                    log.info("Loaded " + scenarioBank.scenarios.size() + " random event scenarios");
                }
            }
            for (String error : bank.errors) {
                log.warn("Villager dialogue, line " + error);
            }
            if (ProneConfig.get().customDialogue) {
                com.pronemod.dialogue.CustomBank custom = com.pronemod.dialogue.CustomBank.load(
                        customDir(), bank, scenarioBank);
                for (String problem : custom.report) {
                    log.warn("Your dialogue: " + problem);
                }
                if (custom.files > 0) {
                    log.info("Loaded " + custom.lines + " lines and " + custom.scenarios + " scenarios from "
                            + custom.files + " of your dialogue files");
                }
                lastCustomReport = custom;
            } else {
                lastCustomReport = null;
            }
            selector = new DialogueSelector(bank);
            log.info("Loaded " + bank.lines.size() + " villager dialogue lines");
        } catch (Exception e) {
            log.error("Couldn't read the villager dialogue lines", e);
        }
    }

    static void registerEvents() {
        ServerTickEvents.END_SERVER_TICK.register(VillagerChat::onServerTick);
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() || !(entity instanceof Villager villager)
                    || !(player instanceof ServerPlayer serverPlayer)) {
                return InteractionResult.PASS;
            }
            return onInteract(serverPlayer, villager, player.getItemInHand(hand));
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof Villager victim && source.getEntity() instanceof Player player) {
                onHit(victim, player);
            }
            // Zombies, skeletons and the like leave the Shady Villager alone.
            return !(entity instanceof ShadyVillager && source.getEntity() instanceof Enemy);
        });
    }

    // ---- talking --------------------------------------------------------------------------------

    /** Ticks after a story during which you can ask about it, and how many questions you get. */
    public static final long STORY_TICKS = 240L;
    public static final int MAX_FOLLOW_UPS = 2;

    /**
     * Server: the player greeted, antagonized or said goodbye to this villager (TalkPayload.GREET...).
     *
     * Talking starts a conversation. Each villager will only talk so long (its patience, from personality and
     * mood): then it ends the conversation itself, and ignores you for a bit. Saying goodbye ends it politely.
     * If the villager just told a story, your next line asks about it.
     */
    public static void talk(ServerPlayer player, Villager villager, int action) {
        if (selector == null || !villager.isAlive() || !player.isAlive()
                || player.distanceToSqr(villager) > (TALK_RANGE + 2.0D) * (TALK_RANGE + 2.0D)) {
            return;
        }
        Level level = player.level();
        long now = level.getGameTime();
        Long last = lastTalk.get(player.getUUID());
        if (last != null && now - last < COOLDOWN) {
            return;
        }
        lastTalk.put(player.getUUID(), now);
        // Just bought something from the Shady Villager? He'd rather talk about that.
        if (villager instanceof ShadyVillager shady && ShadyDeals.followUp(player, shady, action)) {
            return;
        }
        // A random event the villager is in the middle of gets the first say.
        if (com.pronemod.events.RandomEvents.onTalk(player, villager, action)) {
            return;
        }
        // Villagers standing together are talked to as one: one conversation, one opinion of you, several voices.
        List<Villager> party = partyFor(player, villager);
        VillagerGroups.sync(party, player, now);
        Outcome outcome = converse(player, villager, party, action, now);
        VillagerGroups.share(party, player, now);
        if (outcome != null && outcome.chorus && party.size() > 1) {
            VillagerGroups.afterReply(villager, party, player, outcome.antagonized, outcome.topic, outcome.mood, now);
        }
    }

    /** What came of one exchange, for the rest of a group to react to. */
    private record Outcome(String topic, String mood, boolean antagonized, boolean chorus) {
    }

    /** The group around a villager that's within earshot of the player (the villager first), or just the villager. */
    static List<Villager> partyFor(Player player, Villager villager) {
        List<Villager> out = new ArrayList<>();
        for (Villager m : VillagerGroups.party(villager)) {
            if (m == villager || (m.level() == player.level()
                    && player.distanceToSqr(m) <= (TALK_RANGE + 8.0D) * (TALK_RANGE + 8.0D))) {
                out.add(m);
            }
        }
        if (!out.contains(villager)) {
            out.add(0, villager);
        }
        return out;
    }

    /** The group's opinion of the player, for what it says: its own when alone, the average when in a group. */
    private static VillagerMemory.Opinion look(List<Villager> party, Player player, long now) {
        VillagerMemory.Opinion mine = VillagerMemory.get(party.get(0)).opinion(player, now);
        return party.size() > 1 ? mine.view(VillagerGroups.groupScore(party, player, now)) : mine;
    }

    /** How long a group puts up with you: the members' patience averaged, a little longer in company. */
    private static int patience(List<Villager> party, String mood) {
        int sum = 0;
        for (Villager m : party) {
            sum += VillagerMemory.patience(VillagerMemory.personality(m), mood);
        }
        return Math.round((float) sum / party.size()) + (party.size() > 1 ? 1 : 0);
    }

    private static Outcome converse(ServerPlayer player, Villager villager, List<Villager> party, int action,
                                    long now) {
        Level level = player.level();
        boolean group = party.size() > 1;
        ArrayDeque<Integer> mine = playerLines.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>());

        VillagerMemory memory = VillagerMemory.get(villager);
        boolean firstMeeting = true;
        for (Villager m : party) {
            firstMeeting &= !VillagerMemory.get(m).knows(player);
        }
        VillagerMemory.Conversation convo = memory.conversation(player, now);
        String personality = VillagerMemory.personality(villager);
        boolean goodbye = action == TalkPayload.GOODBYE;
        boolean antagonize = action == TalkPayload.ANTAGONIZE;

        convo.awkward(now); // forgets an old greeting streak
        // They've stopped talking to you: they just brush you off (and insults still sting a little).
        if (convo.ignoring(now)) {
            if (goodbye) {
                return null;
            }
            countGreeting(convo, action, now);
            if (antagonize) {
                for (Villager m : party) {
                    VillagerMemory.change(VillagerMemory.get(m).opinion(player, now), -1);
                }
            }
            VillagerMemory.Opinion view = look(party, player, now);
            Facts facts = facts(player, villager, view, firstMeeting, now, personality, convo);
            DialogueLine line = selector.pickTopic(facts, "ignoring", RAND, memory.recentLines);
            if (line != null) {
                memory.remember(line.id);
                queue(new Pending(villager, player, fill(line.text, player), VillagerMemory.mood(view.score),
                        true, 10));
            }
            return null;
        }
        // Nothing to say goodbye to (you can, for a minute or two after you started talking).
        if (goodbye && !convo.active(now) && now >= convo.goodbyeUntil) {
            return null;
        }
        // Whoever was walking along stops for you.
        for (Villager m : party) {
            halt(m, now);
        }
        // To a group, "antagonize" is Interrupt (until they're properly annoyed, then it's the real thing).
        boolean interrupt = group && antagonize && !VillagerMemory.mood(look(party, player, now).score).equals("annoyed");

        // What you say depends on how they felt about you before you said it (that's when you'd apologize)
        Facts facts = facts(player, villager, look(party, player, now), firstMeeting, now, personality, convo);
        String dir = goodbye ? "goodbye" : antagonize ? "antagonize" : "greet";
        DialogueLine said = selector.pickPlayerLine(facts, dir, RAND, mine, interrupt ? "interrupt" : null, convo.intent);
        if (said == null) {
            return null;
        }
        remember(mine, said.id);
        int streak = convo.greetStreak;
        countGreeting(convo, action, now);

        // ...and how they answer depends on how they feel after hearing it (all of them heard it)
        String before = VillagerMemory.mood(look(party, player, now).score);
        boolean respected = false;
        if (antagonize) {
            boolean joke = said.topic().equals("interrupt");
            // roast a wit and they sometimes respect it
            respected = !joke && !group && VillagerMemory.humorous(villager) && !before.equals("annoyed")
                    && RAND.nextInt(100) < 25;
            for (Villager m : party) {
                VillagerMemory.Opinion o = VillagerMemory.get(m).opinion(player, now);
                if (respected && m == villager) {
                    VillagerMemory.change(o, 1);
                    continue;
                }
                // a threat stings more than a plain insult
                VillagerMemory.change(o, joke ? -1 : VillagerMemory.insultCost(VillagerMemory.personality(m))
                        - (said.topic().equals("threat") ? 1 : 0));
                if (!joke) {
                    o.insults++;
                }
            }
        } else if (said.topic().equals("apology")) {
            for (Villager m : party) {
                VillagerMemory.apologized(VillagerMemory.get(m).opinion(player, now), now,
                        VillagerMemory.personality(m));
            }
        } else if (!goodbye) {
            // Greeting the same villager over and over: it stops helping, then it gets weird.
            if (streak >= 6) {
                for (Villager m : party) {
                    VillagerMemory.change(VillagerMemory.get(m).opinion(player, now), -1);
                }
            } else if (streak < 4) {
                for (Villager m : party) {
                    VillagerMemory.greeted(VillagerMemory.get(m).opinion(player, now), now,
                            VillagerMemory.personality(m));
                }
            }
        }
        VillagerMemory.Opinion view = look(party, player, now);
        String mood = VillagerMemory.mood(view.score);
        facts = facts(player, villager, view, firstMeeting, now, personality, convo);
        facts.get("mood").clear();
        facts.add("mood", mood);
        // (the streak counts this greeting now; the villager reacts to how many came before it)
        facts.get("awkward").clear();
        String awkwardBefore = streak >= 5 ? "very" : streak >= 3 ? "mild" : null;
        if (awkwardBefore != null) {
            facts.add("awkward", awkwardBefore);
        }
        for (Map.Entry<String, String> e : said.sets.entrySet()) {
            facts.add(e.getKey(), e.getValue());
        }

        if (convo.intent.stale(now)) {
            // a new conversation picks up what was left of the last one (a grudge fades over a day)
            VillagerMemory.Opinion own = memory.opinion(player, now);
            convo.intent.resume(own.grudge, own.fright, own.feltAt, now);
        }
        convo.intent.noteItem(com.pronemod.dialogue.Slots.item(facts));
        convo.intent.afterPlayer(said, now);
        String feel = convo.intent.replyFeel(said);
        if (feel != null) {
            facts.add("feel", feel);
        }
        DialogueLine reply = respected ? selector.pickTopic(facts, "wit_respect", RAND, memory.recentLines) : null;
        if (reply != null) {
            com.pronemod.events.EventAdvancements.award(player, "worth_a_laugh", "done");
        }
        if (reply == null) {
            reply = selector.pickReply(facts, said, RAND, memory.recentLines, convo.intent);
        }
        if (reply == null) {
            return null;
        }
        memory.remember(reply.id);
        convo.intent.afterReply(reply);
        VillagerMemory.Opinion own = memory.opinion(player, now);
        own.grudge = convo.intent.grievance;
        own.fright = convo.intent.fear;
        own.feltAt = now;
        // worth telling the neighbours about?
        String told = said.topic().equals("threat") ? "threat"
                : convo.intent.apologised ? "apology"
                : antagonize && convo.intent.grievance >= 2 ? "rude"
                : (said.topic().equals("compliment") || said.topic().equals("offer_food")) && mood.equals("friendly")
                ? "kind" : null;
        if (told != null) {
            Gossip.record(villager, player, told, now);
        }

        say(level, player, player.getDisplayName(), fill(com.pronemod.dialogue.Slots.fill(said.text, facts), player));
        for (Villager m : party) {
            lookAt(m, player);
        }
        String replyText = fill(com.pronemod.dialogue.Slots.fill(reply.text, facts), player);
        queue(new Pending(villager, player, replyText, mood, antagonize && !respected,
                REPLY_DELAY + beat(reply)));
        noteJoke(villager, player, memory, reply, replyText, now);
        if (group && isDry(reply) && RAND.nextInt(100) < 35) {
            // somebody in the group who isn't in on it
            List<Villager> straight = new ArrayList<>();
            for (Villager m : party) {
                if (m != villager && !VillagerMemory.humorous(m)) {
                    straight.add(m);
                }
            }
            if (!straight.isEmpty()) {
                speakTopic(straight.get(RAND.nextInt(straight.size())), player, "straight", null,
                        REPLY_DELAY + beat(reply) + 30);
            }
        }

        // A frightened answer to a threat isn't just words: they back away and the conversation is over for now.
        if (antagonize && said.topic().equals("threat") && reply.tones.contains("anxious")
                && !mood.equals("furious")) {
            convo.end();
            convo.goodbyeUntil = Long.MIN_VALUE / 2;
            convo.ignoreUntil = now + 160L;
            for (Villager m : party) {
                holding.remove(m.getUUID());
            }
            walkAway(villager, player);
            return new Outcome(said.topic(), mood, antagonize, true);
        }

        // Keep track of the conversation.
        if (goodbye || mood.equals("furious")) {
            convo.end();
            convo.goodbyeUntil = Long.MIN_VALUE / 2;
            for (Villager m : party) {
                holding.remove(m.getUUID());
            }
            if (mood.equals("furious")) {
                callGolem(villager, player, memory, facts, now);
            }
            return new Outcome(said.topic(), mood, antagonize, true);
        }
        if (convo.exchanges == 0 && now >= convo.goodbyeUntil) {
            // a new conversation: goodbye stays available for 90 to 120 seconds
            convo.goodbyeUntil = now + 1800L + RAND.nextInt(601);
        }
        convo.exchanges++;
        convo.lastAt = now;
        convo.last = dir;
        if (said.conditions.containsKey("story")) {
            convo.followUps++;
            if (convo.followUps >= MAX_FOLLOW_UPS) {
                convo.story = null;
            }
        }
        String story = reply.sets.get("story");
        if (story != null) {
            convo.story = story;
            convo.followUps = 0;
            convo.storyUntil = now + REPLY_DELAY + STORY_TICKS;
        }

        // Out of patience, or insulted when they were already annoyed: they end it, and won't talk for a while.
        boolean ended = false;
        boolean fedUp = antagonize && before.equals("annoyed") && mood.equals("annoyed");
        if (fedUp || convo.exchanges >= patience(party, mood)) {
            ended = true;
            Facts after = facts(player, villager, view, firstMeeting, now, personality, convo);
            after.get("mood").clear();
            after.add("mood", mood);
            DialogueLine dismiss = selector.pickTopic(after, "dismiss", RAND, memory.recentLines);
            if (dismiss != null) {
                memory.remember(dismiss.id);
                queue(new Pending(villager, player, fill(com.pronemod.dialogue.Slots.fill(dismiss.text, after), player), mood, antagonize,
                        REPLY_DELAY + 30));
                if (group) {
                    // and somebody else in the group agrees that's that
                    List<Villager> others = new ArrayList<>(party);
                    others.remove(villager);
                    speakTopic(others.get(RAND.nextInt(others.size())), player, "g_dismiss", null,
                            REPLY_DELAY + 30 + 24 + RAND.nextInt(10));
                }
            }
            convo.end();
            convo.ignoreUntil = now + (mood.equals("annoyed") ? 400L : mood.equals("friendly") ? 80L : 160L);
            if (mood.equals("annoyed")) {
                for (Villager m : party) {
                    walkAway(m, player);
                }
            }
        }
        // Sometimes they add a second thought, coloured by what's still hanging between you ("...Anyway.").
        // Only one to one, and only if the conversation goes on (never after their goodbye or as they walk off).
        if (!ended && !group) {
            int chance = feel == null ? 18 : feel.equals("thawing") ? 55 : 42;
            if (RAND.nextInt(100) < chance) {
                for (String d : convo.intent.did()) {
                    facts.add("did", d);
                }
                DialogueLine extra = selector.pickTopic(facts, "beat", RAND, memory.recentLines);
                if (extra != null) {
                    memory.remember(extra.id);
                    queue(new Pending(villager, player, fill(com.pronemod.dialogue.Slots.fill(extra.text, facts), player),
                            mood, false, REPLY_DELAY + beat(reply) + 38));
                }
            }
        }
        if (convo.active(now)) {
            for (Villager m : party) {
                holding.put(m.getUUID(), new Hold(m, player, group));
            }
        } else {
            for (Villager m : party) {
                holding.remove(m.getUUID());
            }
        }
        // (no chorus over a story: they let the one telling it finish, and you ask about it)
        return new Outcome(said.topic(), mood, antagonize, !ended && story == null);
    }

    /**
     * A group's conversation is over (it ran, or backed off): they let go of you and, if it was you they were
     * dealing with, won't talk to you for a while.
     */
    static void releaseTalk(List<Villager> members, Player player, long ignoreTicks) {
        for (Villager m : members) {
            holding.remove(m.getUUID());
            if (player != null) {
                long now = m.level().getGameTime();
                VillagerMemory.Conversation c = VillagerMemory.get(m).conversation(player, now);
                c.end();
                c.goodbyeUntil = Long.MIN_VALUE / 2;
                c.ignoreUntil = Math.max(c.ignoreUntil, now + ignoreTicks);
            }
        }
    }

    /** An annoyed villager who's had enough of you strolls off. (The Shady Villager just stands there.) */
    private static void walkAway(Villager villager, Player player) {
        if (villager instanceof ShadyVillager || !ProneConfig.get().walkAway) {
            return;
        }
        Vec3 away = DefaultRandomPos.getPosAway(villager, 10, 4, player.position());
        if (away != null) {
            villager.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(away, 0.6F, 1));
        }
    }

    /** Pushed too far: the villager shouts for the nearest iron golem, which comes for you. */
    static void callGolem(Villager villager, ServerPlayer player, VillagerMemory memory, Facts facts,
                                  long now) {
        if (villager instanceof ShadyVillager || !ProneConfig.get().callGolem || player.isCreative()
                || player.isSpectator() || now - memory.lastHelp < 600L) {
            return;
        }
        IronGolem nearest = null;
        double best = Double.MAX_VALUE;
        for (IronGolem golem : villager.level().getEntitiesOfClass(IronGolem.class,
                villager.getBoundingBox().inflate(32.0D), Entity::isAlive)) {
            double d = golem.distanceToSqr(villager);
            if (d < best) {
                best = d;
                nearest = golem;
            }
        }
        if (nearest == null) {
            return;
        }
        memory.lastHelp = now;
        nearest.setTarget(player);
        nearest.setPersistentAngerTarget(player.getUUID());
        nearest.startPersistentAngerTimer();
        if (selector != null) {
            DialogueLine line = selector.pickTopic(facts, "help", RAND, memory.recentLines);
            if (line != null) {
                memory.remember(line.id);
                queue(new Pending(villager, player, fill(line.text, player), "furious", true,
                        REPLY_DELAY + 20));
            }
        }
    }

    private static void countGreeting(VillagerMemory.Conversation convo, int action, long now) {
        if (action == TalkPayload.GREET) {
            convo.greetStreak++;
            convo.greetStreakAt = now;
        } else {
            convo.greetStreak = 0;
        }
    }

    /**
     * Tells the player how this villager (or the group it's in) feels about them, for the talk popup. A group
     * shares one mood (its average) and one conversation, so the popup shows the group as a whole.
     */
    public static void sendMood(ServerPlayer player, Villager villager) {
        long now = player.level().getGameTime();
        List<Villager> party = partyFor(player, villager);
        VillagerMemory.Conversation convo = VillagerGroups.sync(party, player, now);
        int state = convo.ignoring(now) ? MoodPayload.IGNORING
                : convo.active(now) ? MoodPayload.TALKING
                : now < convo.goodbyeUntil ? MoodPayload.WINDOW : MoodPayload.IDLE;
        boolean group = party.size() > 1;
        boolean known = false;
        for (Villager m : party) {
            known |= VillagerMemory.get(m).knows(player);
        }
        String mood = known ? VillagerMemory.mood(look(party, player, now).score) : "neutral";
        String tags = group ? "" : VillagerMemory.personality(villager)
                + (VillagerMemory.humorous(villager) ? "+wry" : "")
                + (com.pronemod.events.RandomEvents.tagged(villager) ? "+event" : "");
        ServerPlayNetworking.send(player, new MoodPayload(villager.getId(), mood, tags, state, party.size()));
    }

    /** A villager in the middle of a conversation with a player: it stays close and faces them. */
    private static final class Hold {
        final Villager villager;
        final ServerPlayer player;
        /** Part of a group: they hold their place in a loose circle instead of crowding in on you. */
        final boolean group;

        Hold(Villager villager, ServerPlayer player, boolean group) {
            this.villager = villager;
            this.player = player;
            this.group = group;
        }
    }

    /** A group member glancing at whoever in the group is speaking, instead of at the player, for a moment. */
    private record Glance(Villager speaker, long until) {
    }

    private static final Map<UUID, Glance> glances = new HashMap<>();
    /** A group stays this far (blocks) from you; farther than that and its members drift closer. */
    private static final double HOLD_NEAR_GROUP = 4.5D;

    private static final java.util.Map<java.util.UUID, Hold> holding = new java.util.HashMap<>();
    /** A talking villager walks over if you're farther than this, and lets you go beyond HOLD_GIVE_UP. */
    private static final double HOLD_NEAR = 3.0D;
    private static final double HOLD_GIVE_UP = 12.0D;

    private static void holdVillagers() {
        Iterator<Hold> it = holding.values().iterator();
        while (it.hasNext()) {
            Hold h = it.next();
            Villager v = h.villager;
            ServerPlayer p = h.player;
            if (!v.isAlive() || v.isRemoved() || !p.isAlive() || p.isRemoved() || v.level() != p.level()) {
                it.remove();
                continue;
            }
            long now = v.level().getGameTime();
            VillagerMemory memory = VillagerMemory.get(v);
            if (!memory.conversation(p, now).active(now) || memory.moodToward(p, now).equals("furious")
                    || (v instanceof ShadyVillager shady && shady.isFleeing())
                    || v.distanceToSqr(p) > HOLD_GIVE_UP * HOLD_GIVE_UP) {
                it.remove();
                continue;
            }
            Glance glance = glances.get(v.getUUID());
            if (glance != null && now < glance.until() && glance.speaker().isAlive() && glance.speaker() != v) {
                v.getLookControl().setLookAt(glance.speaker(), 30.0F, 30.0F);
                v.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(glance.speaker(), true));
            } else {
                lookAt(v, p);
            }
            double near = h.group ? HOLD_NEAR_GROUP : HOLD_NEAR;
            if (v instanceof ShadyVillager) {
                // No village brain to steer: walk him with plain navigation.
                if (v.distanceToSqr(p) > HOLD_NEAR * HOLD_NEAR) {
                    v.getNavigation().moveTo(p, 0.6D);
                } else {
                    v.getNavigation().stop();
                }
            } else if (v.distanceToSqr(p) > near * near) {
                v.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(new EntityTracker(p, false),
                        0.5F, h.group ? 3 : 2));
            } else {
                v.getNavigation().stop();
                v.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            }
        }
    }

    /**
     * Has a villager say a line from a topic that isn't an answer to anything (a group's decision, hangout chatter).
     * With a player the line can talk about them; without one ({@code player == null}) it's overheard chatter.
     * Group decision topics ("g_...") ignore furiousness in the facts, since a furious villager's lines are rare.
     */
    static boolean speakTopic(Villager v, ServerPlayer player, String topic, String cause, int delay) {
        Map<String, String> extra = cause == null ? Map.of() : Map.of("cause", cause);
        return speak(v, player, topic, extra, delay, player == null) != null;
    }

    /**
     * A villager says something to nobody in particular, for anyone passing to overhear (a route remark, chatter
     * in a group). With {@code about} set, the facts are about that player (gossip as you walk by), but it's
     * still said among themselves. Returns the line (its sets= start a thread), or null.
     */
    public static DialogueLine murmur(Villager v, ServerPlayer about, String topic, Map<String, String> extra,
                                      int delay) {
        return speak(v, about, topic, extra, delay, true);
    }

    /**
     * A villager who likes you starts the conversation: it stops what it's doing, turns to you, says something
     * (which can open a story, so your greeting asks about it), and waits for you, as if you'd spoken first.
     */
    public static boolean approach(Villager v, ServerPlayer player, long now) {
        VillagerMemory.Conversation convo = VillagerMemory.get(v).conversation(player, now);
        if (convo.active(now) || convo.ignoring(now) || holding.containsKey(v.getUUID())) {
            return false;
        }
        DialogueLine line = speak(v, player, "approach", Map.of(), 0, false);
        if (line == null) {
            return false;
        }
        halt(v, now);
        lookAt(v, player);
        convo.exchanges = 1;
        convo.lastAt = now;
        convo.last = "greet";
        convo.goodbyeUntil = now + 1800L;
        String story = line.sets.get("story");
        if (story != null) {
            convo.story = story;
            convo.followUps = 0;
            convo.storyUntil = now + REPLY_DELAY + STORY_TICKS;
        }
        holding.put(v.getUUID(), new Hold(v, player, false));
        return true;
    }

    /** A villager says something to a player, unprompted (a curious walker coming over to look). */
    public static DialogueLine murmurTo(Villager v, ServerPlayer player, String topic, Map<String, String> extra,
                                        int delay) {
        DialogueLine line = speak(v, player, topic, extra, delay, false);
        if (line != null) {
            lookAt(v, player);
        }
        return line;
    }

    private static DialogueLine speak(Villager v, ServerPlayer player, String topic, Map<String, String> extra,
                                      int delay, boolean overheard) {
        return speakWith(v, player, topic, extra, delay, overheard, Map.of());
    }

    /** The same, with {name} blanks in the line filled from subs (an event's item, a joke being retold). */
    public static DialogueLine speakWith(Villager v, ServerPlayer player, String topic, Map<String, String> extra,
                                  int delay, boolean overheard, Map<String, String> subs) {
        if (selector == null) {
            return null;
        }
        long now = v.level().getGameTime();
        VillagerMemory memory = VillagerMemory.get(v);
        Facts f;
        String mood = "neutral";
        if (player != null) {
            // a group goes by what the group as a whole thinks of you
            List<Villager> party = partyFor(player, v);
            VillagerMemory.Opinion o = memory.opinion(player, now);
            if (party.size() > 1) {
                o = o.view(VillagerGroups.groupScore(party, player, now));
            }
            mood = VillagerMemory.mood(o.score);
            boolean stranger = true;
            for (Villager m : party) {
                stranger &= !VillagerMemory.get(m).knows(player);
            }
            f = facts(player, v, o, stranger, now, VillagerMemory.personality(v), memory.conversation(player, now));
            if (mood.equals("furious") && topic.startsWith("g_")) {
                f.get("mood").clear();
                f.add("mood", "annoyed");
            }
        } else {
            f = ambientFacts(v);
        }
        for (Map.Entry<String, String> e : extra.entrySet()) {
            f.add(e.getKey(), e.getValue());
        }
        if (!f.has("humor", "dry") && groupTopic(topic) && VillagerGroups.hasWit(v)) {
            f.get("humor").clear();
            f.add("humor", "dry"); // one wit sets the tone for the whole group
        }
        DialogueLine line = selector.pickTopic(f, topic, RAND, memory.recentLines);
        if (line == null) {
            return null;
        }
        memory.remember(line.id);
        String raw = line.text;
        for (Map.Entry<String, String> e : subs.entrySet()) {
            raw = raw.replace("{" + e.getKey() + "}", e.getValue());
        }
        raw = com.pronemod.dialogue.Slots.fill(raw, f);
        String text = player != null ? fill(raw, player) : raw.replace("{player}", "that one");
        Pending p = new Pending(v, overheard ? null : player, text, mood, false, delay + beat(line));
        queue(overheard ? p.overheard() : p);
        return line;
    }

    /** A wit waits a beat before the punchline. */
    static int beat(DialogueLine line) {
        return isDry(line) ? 16 : 0;
    }

    private static boolean isDry(DialogueLine line) {
        return line != null && line.conditions.getOrDefault("humor", Set.of()).contains("dry");
    }

    /** Held items a wit can make a running bit of. */
    private static final Set<String> CALLBACKS = Set.of("sword", "bow", "axe", "emerald", "diamond", "flower",
            "bread", "book", "map", "fishing_rod", "pickaxe", "fish", "cake", "torch", "shears", "potion", "hoe",
            "golden_apple");

    /** The latest joke a wit made at someone: neighbours may repeat it (not saved). */
    private record Joke(String witJob, String target, String text, long at) {
    }

    private static Joke lastJoke;

    /** After a wit's reply: remember it for later (a callback next visit, gossip around the village). */
    private static void noteJoke(Villager v, ServerPlayer player, VillagerMemory memory, DialogueLine reply,
                                 String text, long now) {
        VillagerMemory.Opinion o = memory.opinion(player, now);
        if (reply.conditions.containsKey("callback")) {
            o.callback = null; // delivered
        }
        if (reply.conditions.containsKey("past")) {
            VillagerMemory.eventBroughtUp(o); // they've mentioned it now
        }
        if (!isDry(reply)) {
            return;
        }
        lastJoke = new Joke(job(v), player.getName().getString(), text, now);
        if (!reply.conditions.containsKey("callback")) {
            for (String tag : held(player.getMainHandItem())) {
                if (CALLBACKS.contains(tag)) {
                    o.callback = tag;
                    o.callbackAt = now;
                    break;
                }
            }
        }
    }

    /**
     * A neighbour repeats a wit's recent joke to the one beside them. Returns whether it did (a chance, and only
     * for a joke from the last few minutes).
     */
    static boolean gossipJoke(Villager teller, Villager listener, long now) {
        Joke j = lastJoke;
        if (selector == null || j == null || now - j.at() < 400L || now - j.at() > 12000L
                || RAND.nextInt(100) >= 14) {
            return false;
        }
        String who = switch (j.witJob()) {
            case "none" -> "a neighbour";
            case "nitwit" -> "the nitwit";
            case "shady" -> "the hooded one";
            default -> "the " + j.witJob();
        };
        DialogueLine line = speakWith(teller, null, "joke_gossip", Map.of(), 4, true,
                Map.of("wit", who, "joke", j.text(), "target", j.target()));
        if (line == null) {
            return false;
        }
        lastJoke = null;
        speakWith(listener, null, "joke_gossip_reply", Map.of(), 24, true, Map.of());
        return true;
    }

    /** Topics a group says as a group (decisions, chorus, hangout chatter). */
    private static boolean groupTopic(String topic) {
        return topic.startsWith("g_") || topic.equals("chime") || topic.equals("backup")
                || topic.equals("hangout") || topic.equals("hangout_reply");
    }

    /** What's true about a villager with nobody talking to it: for chatter between villagers. */
    static Facts ambientFacts(Villager v) {
        Level level = v.level();
        Facts f = new Facts();
        f.add("mood", "neutral");
        f.add("personality", VillagerMemory.personality(v));
        f.add("humor", VillagerMemory.humorous(v) ? "dry" : "sincere");
        f.add("age", v.isBaby() ? "baby" : "adult");
        f.add("job", job(v));
        f.add("time", level.isDay() ? "day" : "night");
        if (level.isThundering()) {
            f.add("weather", "rain").add("weather", "thunder");
        } else {
            f.add("weather", level.isRaining() ? "rain" : "clear");
        }
        String group = VillagerGroups.sizeName(v);
        if (group != null) {
            f.add("group", group);
        }
        if (!level.getEntitiesOfClass(IronGolem.class, v.getBoundingBox().inflate(16.0D, 8.0D, 16.0D),
                Entity::isAlive).isEmpty()) {
            f.add("near", "golem");
        }
        com.pronemod.routes.RouteTag route = com.pronemod.routes.VillagerRoutes.walking(v);
        if (route != null) {
            f.add("route", route.id());
        }
        return f;
    }

    /** Whether a villager is in the middle of a conversation (it stays put and faces the player). */
    public static boolean talkingTo(Villager v) {
        return holding.containsKey(v.getUUID());
    }

    /** Whether some villager is in a conversation with this player right now. */
    public static boolean busyWith(Player player) {
        for (Hold h : holding.values()) {
            if (h.player == player) {
                return true;
            }
        }
        return false;
    }

    /** The player says something in chat (the same "<Name> text" form as every other line). */
    static void playerSay(ServerPlayer player, String text) {
        say(player.level(), player, player.getDisplayName(), text);
    }

    /** A villager will answer in a moment (after the usual pause), looking at the player meanwhile. */
    static void queueSay(Villager villager, ServerPlayer player, String text, String mood, boolean antagonized) {
        halt(villager, player.level().getGameTime());
        lookAt(villager, player);
        queue(new Pending(villager, player, text, mood, antagonized, REPLY_DELAY));
    }

    /** The Shady Villager says something in chat (same form as any villager, with a low, muttering voice). */
    public static void shadySay(Villager v, String text) {
        Level level = v.level();
        say(level, v, v.getDisplayName().copy().withStyle(ChatFormatting.GREEN), text);
        level.playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.VILLAGER_AMBIENT, SoundSource.NEUTRAL, 1.0F,
                0.7F + RAND.nextFloat() * 0.15F);
    }

    private static void onServerTick(MinecraftServer server) {
        ShadySpawner.tick(server);
        VillagerBoost.tick(server);
        Gossip.tick(server);
        Approach.tick(server);
        VillagerGroups.tick(server);
        com.pronemod.routes.VillagerRoutes.tick(server);
        Overheard.tick(server);
        com.pronemod.events.RandomEvents.tick(server);
        tickNods();
        if (server.getTickCount() % 10 == 0 && !resumes.isEmpty()) {
            resumeWalks(server.overworld().getGameTime());
        }
        if (server.getTickCount() % 2 == 0 && !holding.isEmpty()) {
            holdVillagers();
        }
        // Villagers whose turn it is answer.
        Iterator<Pending> it = pending.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (!p.villager.isAlive() || p.villager.isRemoved()) {
                it.remove();
                continue;
            }
            if (p.player != null && !p.mood.equals("furious")) {
                lookAt(p.villager, p.player);
            }
            if (--p.ticks > 0) {
                continue;
            }
            it.remove();
            answer(p);
            if (p.player != null && p.player.isAlive() && !p.player.isRemoved()) {
                sendMood(p.player, p.villager);
            }
        }
        if (server.getTickCount() % 5 == 0) {
            for (ServerLevel level : server.getAllLevels()) {
                trackChases(level);
            }
        }
        // Monsters that have picked the Shady Villager as a target forget about him.
        if (server.getTickCount() % 4 == 0) {
            for (ServerLevel level : server.getAllLevels()) {
                ignoreShady(level);
            }
        }
        // Villagers run from players they're furious with, and shove whatever threatens them.
        if (server.getTickCount() % 10 == 0) {
            for (ServerLevel level : server.getAllLevels()) {
                shoveThreats(level);
                for (ServerPlayer player : level.players()) {
                    flee(level, player);
                }
            }
        }
    }

    private static void answer(Pending p) {
        Villager v = p.villager;
        Level level = v.level();
        int flags = (p.overheard ? LinePayload.OVERHEARD : 0)
                | (p.antagonized || p.mood.equals("annoyed") || p.mood.equals("furious") ? LinePayload.CROSS : 0)
                | (p.mood.equals("friendly") && !p.antagonized ? LinePayload.WARM : 0);
        say(level, v, v.getDisplayName().copy().withStyle(ChatFormatting.GREEN), p.text, flags);
        if (p.overheard) {
            // chatter: a quiet murmur, no nodding at anyone
            level.playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.VILLAGER_AMBIENT, SoundSource.NEUTRAL,
                    0.45F, (v.isBaby() ? 1.5F : 1.0F) + (RAND.nextFloat() - RAND.nextFloat()) * 0.2F);
            return;
        }
        float pitch = (v.isBaby() ? 1.5F : 1.0F) + (RAND.nextFloat() - RAND.nextFloat()) * 0.2F;
        SoundEvent sound;
        if (p.mood.equals("furious")) {
            sound = SoundEvents.VILLAGER_HURT;
            level.broadcastEntityEvent(v, (byte) 13);
        } else if (p.antagonized || p.mood.equals("annoyed")) {
            sound = SoundEvents.VILLAGER_NO;
            level.broadcastEntityEvent(v, (byte) 13);
        } else if (p.mood.equals("friendly")) {
            sound = SoundEvents.VILLAGER_YES;
            level.broadcastEntityEvent(v, (byte) 14);
        } else {
            sound = SoundEvents.VILLAGER_AMBIENT;
        }
        level.playSound(null, v.getX(), v.getY(), v.getZ(), sound, SoundSource.NEUTRAL, 1.0F, pitch);
        startNod(v, p.mood, p.antagonized);
        if (p.player != null && holding.containsKey(v.getUUID())) {
            // the rest of the group turns to whoever is speaking, and a friendly group nods along
            for (Villager m : VillagerGroups.party(v)) {
                if (m != v && holding.containsKey(m.getUUID())) {
                    glances.put(m.getUUID(), new Glance(v, level.getGameTime() + 40L));
                    if (p.mood.equals("friendly") && RAND.nextInt(100) < 35) {
                        startNod(m, "neutral", false);
                    }
                }
            }
            if (glances.size() > 200) {
                glances.values().removeIf(g -> g.until() < level.getGameTime());
            }
        }
    }

    public static void lookAt(Villager villager, Player player) {
        villager.getLookControl().setLookAt(player, 30.0F, 30.0F);
        villager.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(player, true));
    }

    /** A line in chat for everyone within earshot, in the usual "<Name> text" form. */
    private static void say(Level level, Entity speaker, Component name, String text) {
        say(level, speaker, name, text, speaker instanceof Player ? LinePayload.PLAYER : 0);
    }

    /** How far (blocks) overheard chatter carries. */
    public static final double OVERHEAR_RANGE = 16.0D;

    /**
     * A line for everyone within earshot. Players with the mod get it as a {@link LinePayload} (their own setting
     * decides subtitle, chat or both); players without it get the usual "<Name> text" chat line. Overheard chatter
     * only reaches those close by, and never clutters the chat of players without the mod.
     */
    /** If set, every line said anywhere is also passed here as "Name: text" (the self-test's transcript). */
    public static java.util.function.Consumer<String> transcript;

    private static void say(Level level, Entity speaker, Component name, String text, int flags) {
        if (transcript != null) {
            transcript.accept("(t" + level.getServer().getTickCount() + ") " + name.getString() + " #" + speaker.getId() + ((flags & LinePayload.OVERHEARD) != 0 ? " (overheard)" : "") + ": " + text);
        }
        boolean overheard = (flags & LinePayload.OVERHEARD) != 0;
        double range = overheard ? OVERHEAR_RANGE : ProneConfig.get().chatRange;
        Component line = Component.translatable("chat.type.text", name, Component.literal(text));
        int color = name.getStyle().getColor() != null ? name.getStyle().getColor().getValue() : 0xFFFFFF;
        LinePayload payload = new LinePayload(speaker.getId(), name.getString(), color, text, flags);
        for (Player p : level.players()) {
            if (p instanceof ServerPlayer sp && p.distanceToSqr(speaker) <= range * range) {
                sayTo(sp, payload, line);
            }
        }
    }

    private static void sayTo(ServerPlayer sp, LinePayload payload, Component chat) {
        if (ServerPlayNetworking.canSend(sp, LinePayload.TYPE)) {
            ServerPlayNetworking.send(sp, payload);
        } else if ((payload.flags() & LinePayload.OVERHEARD) == 0) {
            sp.sendSystemMessage(chat);
        }
    }

    /** A villager says something to one player only (refusing to trade). */
    private static void sayToOne(ServerPlayer sp, Villager v, String text, int flags) {
        if (transcript != null) {
            transcript.accept(v.getDisplayName().getString() + " (to you): " + text);
        }
        Component name = v.getDisplayName().copy().withStyle(ChatFormatting.GREEN);
        sayTo(sp, new LinePayload(v.getId(), name.getString(), 0x55FF55, text, flags),
                Component.translatable("chat.type.text", name, Component.literal(text)));
    }

    private static String fill(String text, Player player) {
        return text.replace("{player}", player.getName().getString());
    }

    private static void remember(ArrayDeque<Integer> recent, int id) {
        recent.addLast(id);
        while (recent.size() > 8) {
            recent.removeFirst();
        }
    }

    // ---- refusing to trade, running away, seeing you hit someone -----------------------------

    /** Right-clicking a villager that's annoyed with you: no shop, just a few words. */
    private static InteractionResult onInteract(ServerPlayer player, Villager villager, ItemStack held) {
        if (villager instanceof ShadyVillager shady) {
            return held.is(Items.NAME_TAG) ? InteractionResult.PASS : ShadyDeals.interact(player, shady);
        }
        if (villager.isBaby() || held.is(Items.NAME_TAG) || held.getItem() instanceof SpawnEggItem) {
            return InteractionResult.PASS;
        }
        VillagerMemory memory = VillagerMemory.get(villager);
        long now = player.level().getGameTime();
        String mood = memory.moodToward(player, now);
        if (mood.equals("annoyed") || mood.equals("furious")) {
            if (selector != null && now - memory.lastRefusal >= 40L) {
                memory.lastRefusal = now;
                Facts facts = facts(player, villager, memory.opinion(player, now), false, now,
                        VillagerMemory.personality(villager), null);
                DialogueLine line = selector.pickRefusal(facts, RAND, memory.recentLines);
                if (line != null) {
                    memory.remember(line.id);
                    sayToOne(player, villager, fill(line.text, player), LinePayload.CROSS);
                    villager.level().playSound(null, villager.getX(), villager.getY(), villager.getZ(),
                            SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1.0F, 1.0F);
                    villager.level().broadcastEntityEvent(villager, (byte) 13);
                }
            }
            return InteractionResult.SUCCESS;
        }
        VillagerMemory.shopped(memory.opinion(player, now), now);
        return InteractionResult.PASS;
    }

    // ---- chasing ---------------------------------------------------------------------------------

    /** One player and one villager nearby: is one running after the other? */
    private static final class Chase {
        Vec3 lastPlayer;
        Vec3 lastVillager;
        int you;
        int it;
        boolean youOn;
        boolean itOn;
        long seen;
        long spokeYou = Long.MIN_VALUE / 2;
        long spokeIt = Long.MIN_VALUE / 2;
    }

    private record ChaseKey(UUID player, UUID villager) {
    }

    private static final Map<ChaseKey, Chase> chases = new HashMap<>();
    private static final long CHASE_SPEAK_GAP = 700L;
    private static final Map<UUID, Long> groupChase = new HashMap<>();

    private static ChaseKey chaseKey(Player player, Villager v) {
        return new ChaseKey(player.getUUID(), v.getUUID());
    }

    /** "you" if you're chasing this villager, "it" if it's following you, or null. */
    private static String chaseOf(Player player, Villager v, long now) {
        Chase c = chases.get(chaseKey(player, v));
        if (c == null || now - c.seen > 20L) {
            return null;
        }
        return c.youOn ? "you" : c.itOn ? "it" : null;
    }

    /**
     * Every few ticks, compare where each nearby player and villager were: you're chasing it if you're closing in
     * while it moves away, and it's following you if it closes in while you move away. Held for a few samples
     * so a single step doesn't count. When a chase starts the villager says something about it.
     */
    private static void trackChases(ServerLevel level) {
        long now = level.getGameTime();
        chases.values().removeIf(c -> now - c.seen > 100L);
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            for (Villager v : level.getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(10.0D),
                    Entity::isAlive)) {
                if (v instanceof ShadyVillager) {
                    continue;
                }
                Chase c = chases.computeIfAbsent(chaseKey(player, v), k -> new Chase());
                Vec3 pp = player.position();
                Vec3 pv = v.position();
                if (c.lastPlayer != null && now - c.seen <= 20L) {
                    double dx = pv.x - pp.x;
                    double dz = pv.z - pp.z;
                    double dist = Math.sqrt(dx * dx + dz * dz);
                    if (dist > 1.2D && dist < 9.0D) {
                        dx /= dist;
                        dz /= dist;
                        // blocks moved since the last sample, along the line from you to it
                        double playerToward = (pp.x - c.lastPlayer.x) * dx + (pp.z - c.lastPlayer.z) * dz;
                        double villagerAway = (pv.x - c.lastVillager.x) * dx + (pv.z - c.lastVillager.z) * dz;
                        boolean you = playerToward > 0.5D && villagerAway > 0.25D;
                        boolean it = villagerAway < -0.25D && playerToward < -0.4D;
                        c.you = you ? Math.min(c.you + 1, 8) : Math.max(0, c.you - 1);
                        c.it = it ? Math.min(c.it + 1, 8) : Math.max(0, c.it - 1);
                    } else {
                        c.you = Math.max(0, c.you - 1);
                        c.it = Math.max(0, c.it - 1);
                    }
                    boolean wasYou = c.youOn;
                    boolean wasIt = c.itOn;
                    c.youOn = c.you >= 5 || (c.youOn && c.you > 1);
                    c.itOn = c.it >= 5 || (c.itOn && c.it > 1);
                    if (c.youOn && !wasYou && now - c.spokeYou > CHASE_SPEAK_GAP) {
                        c.spokeYou = now;
                        chaseShout(player, v, "chased", now);
                    } else if (c.itOn && !wasIt && now - c.spokeIt > CHASE_SPEAK_GAP) {
                        c.spokeIt = now;
                        chaseShout(player, v, "following", now);
                    }
                }
                c.lastPlayer = pp;
                c.lastVillager = pv;
                c.seen = now;
            }
        }
    }

    /** The villager says something about being chased ("chased"), or about following you ("following"). */
    private static void chaseShout(ServerPlayer player, Villager v, String topic, long now) {
        if (selector == null) {
            return;
        }
        VillagerMemory memory = VillagerMemory.get(v);
        VillagerMemory.Opinion opinion = memory.opinion(player, now);
        String mood = VillagerMemory.mood(opinion.score);
        if (mood.equals("furious") || memory.conversation(player, now).ignoring(now)) {
            return;
        }
        // A group shouts as one: just one of them says something about a chase, not all at once.
        List<Villager> party = VillagerGroups.party(v);
        if (party.size() > 1) {
            UUID key = GroupRule.lead(party).getUUID();
            Long at = groupChase.get(key);
            if (at != null && now - at < 400L) {
                return;
            }
            groupChase.put(key, now);
            if (groupChase.size() > 200) {
                groupChase.values().removeIf(t -> now - t > 400L);
            }
        }
        Facts f = facts(player, v, opinion, !memory.knows(player), now, VillagerMemory.personality(v),
                memory.conversation(player, now));
        DialogueLine line = selector.pickTopic(f, topic, RAND, memory.recentLines);
        if (line != null) {
            memory.remember(line.id);
            queue(new Pending(v, player, fill(line.text, player), mood, false, 4));
        }
    }

    // ---- shoving ---------------------------------------------------------------------------------

    /** How close a threat has to be to get shoved, and how long a villager waits between shoves (ticks). */
    private static final double SHOVE_RANGE = 2.6D;
    private static final long SHOVE_COOLDOWN = 50L;
    private static final Map<UUID, Long> shoveAt = new HashMap<>();

    /**
     * Villagers shove what threatens them: a monster right next to them, or a player they're furious with.
     * With several in reach, they go for the most dangerous one (hits harder, is after them, closer).
     */
    private static void shoveThreats(ServerLevel level) {
        if (!ProneConfig.get().shove) {
            return;
        }
        long now = level.getGameTime();
        shoveAt.values().removeIf(t -> now - t > 400L);
        // Look from the threats in toward the villagers (a few monsters, a few players), rather than from every
        // villager out: with nothing dangerous about, this costs one query per player.
        Set<LivingEntity> threats = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()) {
                threats.add(player);
                threats.addAll(level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(24.0D),
                        e -> e instanceof Enemy && e.isAlive()));
            }
        }
        Set<Villager> seen = new HashSet<>();
        for (LivingEntity threat : threats) {
            for (Villager v : level.getEntitiesOfClass(Villager.class, threat.getBoundingBox().inflate(SHOVE_RANGE),
                    Entity::isAlive)) {
                if (!(v instanceof ShadyVillager) && !v.isBaby() && seen.add(v)) {
                    shove(level, v, now);
                }
            }
        }
    }

    private static void shove(ServerLevel level, Villager v, long now) {
        Long last = shoveAt.get(v.getUUID());
        if (last != null && now - last < SHOVE_COOLDOWN) {
            return;
        }
        VillagerMemory memory = VillagerMemory.get(v);
        LivingEntity target = null;
        double best = 0.0D;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, v.getBoundingBox().inflate(SHOVE_RANGE),
                x -> x != v && x.isAlive())) {
            double near = SHOVE_RANGE - e.distanceTo(v);
            double danger;
            if (e instanceof ServerPlayer p) {
                if (p.isCreative() || p.isSpectator() || !memory.moodToward(p, now).equals("furious")) {
                    continue;
                }
                danger = 6.0D + near;
            } else if (e instanceof Enemy) {
                double hit = e.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)
                        ? e.getAttributeValue(Attributes.ATTACK_DAMAGE) : 2.0D;
                danger = hit + (e instanceof Mob m && m.getTarget() == v ? 3.0D : 0.0D) + near;
            } else {
                continue;
            }
            if (danger > best) {
                best = danger;
                target = e;
            }
        }
        if (target == null) {
            return;
        }
        shoveAt.put(v.getUUID(), now);
        v.getNavigation().stop();
        v.getLookControl().setLookAt(target, 30.0F, 30.0F);
        v.swing(InteractionHand.MAIN_HAND);
        target.knockback(target instanceof Player ? 0.9D : 0.7D, v.getX() - target.getX(), v.getZ() - target.getZ());
        target.hurtMarked = true;
        level.sendParticles(ParticleTypes.POOF, (v.getX() + target.getX()) / 2.0D, v.getY() + 1.0D,
                (v.getZ() + target.getZ()) / 2.0D, 6, 0.15D, 0.2D, 0.15D, 0.01D);
        level.playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.NEUTRAL,
                1.0F, 0.8F + RAND.nextFloat() * 0.2F);
    }

    /** Monsters never go for the Shady Villager: anything that picked him as a target drops it. */
    private static void ignoreShady(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            for (ShadyVillager shady : level.getEntitiesOfClass(ShadyVillager.class,
                    player.getBoundingBox().inflate(64.0D), Entity::isAlive)) {
                for (Mob m : level.getEntitiesOfClass(Mob.class, shady.getBoundingBox().inflate(32.0D),
                        x -> x instanceof Enemy && x.getTarget() == shady)) {
                    m.setTarget(null);
                    m.getNavigation().stop();
                }
            }
        }
    }

    /** Furious villagers near this player walk away from them. */
    private static void flee(ServerLevel level, ServerPlayer player) {
        if (player.isSpectator()) {
            return;
        }
        long now = level.getGameTime();
        AABB around = player.getBoundingBox().inflate(FLEE_RANGE, 6.0D, FLEE_RANGE);
        for (Villager v : level.getEntitiesOfClass(Villager.class, around, Entity::isAlive)) {
            if (v instanceof ShadyVillager) {
                continue; // he only ever runs when you hit him
            }
            VillagerMemory memory = VillagerMemory.get(v);
            if (!memory.moodToward(player, now).equals("furious")) {
                continue;
            }
            Vec3 away = DefaultRandomPos.getPosAway(v, 16, 7, player.position());
            if (away != null) {
                com.pronemod.routes.VillagerRoutes.hurry(v, 60L);
                v.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(away, 0.75F, 0));
            }
        }
    }

    /** Hitting a villager: it remembers, and so does every villager that saw it happen. */
    private static void onHit(Villager victim, Player player) {
        if (victim instanceof ShadyVillager shady) {
            shady.startFleeing(player);
        }
        long now = victim.level().getGameTime();
        AABB around = victim.getBoundingBox().inflate(16.0D, 8.0D, 16.0D);
        for (Villager v : victim.level().getEntitiesOfClass(Villager.class, around, Entity::isAlive)) {
            if (v != victim && !v.hasLineOfSight(victim)) {
                continue;
            }
            VillagerMemory memory = VillagerMemory.get(v);
            VillagerMemory.Opinion o = memory.opinion(player, now);
            VillagerMemory.change(o, v == victim ? -5 : -3);
            VillagerMemory.witnessed(o, now);
            o.insults += v == victim ? 2 : 0;
            if (v == victim && player instanceof ServerPlayer sp && VillagerMemory.mood(o.score).equals("furious")) {
                callGolem(v, sp, memory, facts(player, v, o, false, now, VillagerMemory.personality(v), null), now);
            }
        }
        Gossip.record(victim, player, "hit", now);
        if (player instanceof ServerPlayer sp) {
            VillagerGroups.gossip(victim, player, -5, true, now);
            VillagerGroups.decide(victim, sp, "player", true, now);
        }
    }

    // ---- what's true right now ----------------------------------------------------------------

    static Facts facts(Player player, Villager villager, VillagerMemory.Opinion opinion, boolean firstMeeting,
                       long now, String personality, VillagerMemory.Conversation convo) {
        Level level = player.level();
        Facts f = new Facts();
        f.add("mood", VillagerMemory.mood(opinion.score));
        String lean = VillagerMemory.lean(opinion.score);
        if (lean != null) {
            f.add("lean", lean);
        }
        f.add("personality", personality);
        f.add("humor", VillagerMemory.humorous(villager) ? "dry" : "sincere");
        // what they were in the middle of (a walk waits while you talk), for excuses and goodbyes
        com.pronemod.routes.RouteTag walking = com.pronemod.routes.VillagerRoutes.walking(villager);
        if (walking != null) {
            f.add("route", walking.id());
        }
        if (convo != null) {
            if (convo.last == null) {
                f.add("last", "none"); // nothing said yet this conversation: the very first words
                // a random event they had with you lately, and how it went
                String past = VillagerMemory.pastEvent(opinion, now);
                if (past != null) {
                    f.add("past", past);
                    f.add("outcome", VillagerMemory.pastOutcome(opinion));
                }
                // a wit's running bit: you're holding what they joked about last time
                if (opinion.callback != null && now - opinion.callbackAt >= 1200L
                        && now - opinion.callbackAt < 240000L) {
                    for (String tag : held(player.getMainHandItem())) {
                        if (tag.equals(opinion.callback)) {
                            f.add("callback", tag);
                            break;
                        }
                    }
                }
            }
            String awkward = convo.awkward(now);
            if (awkward != null) {
                f.add("awkward", awkward);
            }
            if (convo.last != null) {
                f.add("last", convo.last);
            }
            if (convo.story != null && now < convo.storyUntil) {
                f.add("story", convo.story);
            }
        }
        f.add("age", villager.isBaby() ? "baby" : "adult");
        f.add("job", job(villager));
        if (villager instanceof ShadyVillager shady) {
            f.add("dealer", shady.typeName());
        }
        String chase = chaseOf(player, villager, now);
        if (chase != null) {
            f.add("chase", chase);
        }
        String group = VillagerGroups.sizeName(villager);
        if (group != null) {
            f.add("group", group);
        }
        for (String tag : held(player.getMainHandItem())) {
            f.add("held", tag);
        }

        // Crawling (vanilla's swimming pose on land) counts as prone. Sitting and seats come with the poses.
        if (player.getPose() == Pose.SWIMMING && !player.isInWater()) {
            f.add("state", "prone");
        }
        Entity vehicle = player.getVehicle();
        if (vehicle instanceof AbstractHorse || vehicle instanceof Pig || vehicle instanceof Strider) {
            f.add("state", "mounted");
        }
        // (No "sneaking": you crouch to talk, so every conversation would be about sneaking.)
        if (player.getHealth() <= 6.0F) {
            f.add("state", "low_health");
        }
        if (player.getFoodData().getFoodLevel() <= 6) {
            f.add("state", "hungry");
        }
        if (player.isOnFire()) {
            f.add("state", "burning");
        }
        if (player.isInWaterRainOrBubble()) {
            f.add("state", "wet");
        }
        armor(player, f);

        f.add("time", level.isDay() ? "day" : "night");
        if (level.isThundering()) {
            f.add("weather", "rain").add("weather", "thunder");
        } else {
            f.add("weather", level.isRaining() ? "rain" : "clear");
        }
        AABB around = villager.getBoundingBox();
        if (!level.getEntitiesOfClass(Zombie.class, around.inflate(12.0D, 6.0D, 12.0D), Entity::isAlive).isEmpty()) {
            f.add("near", "zombie");
        }
        if (!level.getEntitiesOfClass(IronGolem.class, around.inflate(16.0D, 8.0D, 16.0D), Entity::isAlive)
                .isEmpty()) {
            f.add("near", "golem");
        }
        if (firstMeeting) {
            f.add("history", "first_meeting");
        }
        if (VillagerMemory.shoppedRecently(opinion, now)) {
            f.add("history", "shopped");
        }
        if (VillagerMemory.rude(opinion)) {
            f.add("history", "rude");
        }
        if (VillagerMemory.regular(opinion)) {
            f.add("history", "regular");
        }
        if (VillagerMemory.heardBad(opinion, now)) {
            f.add("history", "heard_bad");
        }
        if (VillagerMemory.heardGood(opinion, now)) {
            f.add("history", "heard_good");
        }
        if (VillagerMemory.witnessedRecently(opinion, now)) {
            f.add("history", "witnessed");
        }
        // what the neighbours have been saying about you
        Gossip.News heard = Gossip.heard(opinion, now);
        if (heard != null) {
            f.add("gossip", heard.kind());
            f.add("victim", heard.victim());
        }
        return f;
    }

    /** The villager's profession id: none, nitwit, armorer, librarian... */
    public static String job(Villager v) {
        if (v instanceof ShadyVillager) {
            return "shady";
        }
        return BuiltInRegistries.VILLAGER_PROFESSION.getKey(v.getVillagerData().getProfession()).getPath();
    }

    private static void armor(Player player, Facts f) {
        int worn = 0;
        int diamond = 0;
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET}) {
            ItemStack piece = player.getItemBySlot(slot);
            if (piece.isEmpty()) {
                continue;
            }
            worn++;
            if (piece.is(Items.DIAMOND_HELMET) || piece.is(Items.DIAMOND_CHESTPLATE)
                    || piece.is(Items.DIAMOND_LEGGINGS) || piece.is(Items.DIAMOND_BOOTS)) {
                diamond++;
            }
            if (slot == EquipmentSlot.HEAD && piece.is(Items.CARVED_PUMPKIN)) {
                f.add("state", "pumpkin_head");
            }
        }
        if (worn == 0) {
            f.add("state", "no_armor");
        } else if (diamond >= 3) {
            f.add("state", "diamond_armor");
        }
    }

    /** Sorts what you're holding into the groups the lines talk about (an item can be in several). */
    static List<String> held(ItemStack stack) {
        List<String> tags = new ArrayList<>();
        if (stack.isEmpty()) {
            tags.add("none");
            return tags;
        }
        Item i = stack.getItem();
        if (any(stack, Items.COOKED_PORKCHOP, Items.COOKED_BEEF, Items.COOKED_CHICKEN, Items.COOKED_MUTTON,
                Items.COOKED_RABBIT)) {
            tags.add("meat_cooked");
        } else if (any(stack, Items.PORKCHOP, Items.BEEF, Items.CHICKEN, Items.MUTTON, Items.RABBIT)) {
            tags.add("meat_raw");
        } else if (stack.is(Items.ROTTEN_FLESH)) {
            tags.add("rotten_flesh");
        } else if (i instanceof SwordItem) {
            tags.add("sword");
            if (stack.is(Items.DIAMOND_SWORD)) {
                tags.add("sword_diamond");
            } else if (stack.is(Items.NETHERITE_SWORD)) {
                tags.add("sword_netherite");
            }
        } else if (i instanceof BowItem || i instanceof CrossbowItem) {
            tags.add("bow");
        } else if (i instanceof AxeItem) {
            tags.add("axe");
        } else if (i instanceof PickaxeItem) {
            tags.add("pickaxe");
            if (stack.is(Items.DIAMOND_PICKAXE) || stack.is(Items.NETHERITE_PICKAXE)) {
                tags.add("pickaxe_diamond");
            }
        } else if (i instanceof HoeItem) {
            tags.add("hoe");
        } else if (i instanceof FishingRodItem) {
            tags.add("fishing_rod");
        } else if (any(stack, Items.TNT, Items.FLINT_AND_STEEL, Items.FIRE_CHARGE)) {
            tags.add("explosive");
        } else if (stack.is(Items.EMERALD)) {
            tags.add("emerald");
        } else if (stack.is(Items.DIAMOND)) {
            tags.add("diamond");
        } else if (any(stack, Items.GOLD_INGOT, Items.GOLD_NUGGET)) {
            tags.add("gold");
        } else if (any(stack, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE)) {
            tags.add("golden_apple");
        } else if (stack.is(ItemTags.SMALL_FLOWERS)) {
            tags.add("flower");
        } else if (stack.is(Items.BREAD)) {
            tags.add("bread");
        } else if (stack.is(Items.WHEAT)) {
            tags.add("wheat");
        } else if (stack.is(Items.CAKE)) {
            tags.add("cake");
        } else if (any(stack, Items.COOKIE, Items.PUMPKIN_PIE)) {
            tags.add("sweets");
        } else if (stack.is(Items.ENCHANTED_BOOK)) {
            tags.add("book");
            tags.add("enchanted_book");
        } else if (any(stack, Items.BOOK, Items.WRITABLE_BOOK, Items.WRITTEN_BOOK)) {
            tags.add("book");
        } else if (any(stack, Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION)) {
            tags.add("potion");
        } else if (stack.is(Items.COMPASS)) {
            tags.add("map");
            tags.add("compass");
        } else if (any(stack, Items.MAP, Items.FILLED_MAP, Items.CLOCK)) {
            tags.add("map");
        } else if (any(stack, Items.COD, Items.SALMON, Items.COOKED_COD, Items.COOKED_SALMON, Items.TROPICAL_FISH,
                Items.PUFFERFISH)) {
            tags.add("fish");
        } else if (stack.is(Items.DRAGON_EGG)) {
            tags.add("dragon_egg");
        } else if (stack.is(Items.EGG)) {
            tags.add("egg");
        } else if (any(stack, Items.TORCH, Items.SOUL_TORCH)) {
            tags.add("torch");
        } else if (stack.is(Items.MILK_BUCKET)) {
            tags.add("milk");
        } else if (stack.is(Items.BONE_MEAL)) {
            tags.add("bone_meal");
        } else if (stack.is(Items.STICK)) {
            tags.add("stick");
        } else if (any(stack, Items.COAL, Items.CHARCOAL)) {
            tags.add("coal");
        } else if (stack.is(Items.IRON_INGOT)) {
            tags.add("iron");
        } else if (any(stack, Items.LEATHER_CHESTPLATE, Items.CHAINMAIL_CHESTPLATE, Items.IRON_CHESTPLATE,
                Items.GOLDEN_CHESTPLATE, Items.DIAMOND_CHESTPLATE, Items.NETHERITE_CHESTPLATE)) {
            tags.add("chestplate");
        } else if (stack.is(Items.ENDER_PEARL)) {
            tags.add("ender_pearl");
        } else if (stack.is(Items.FLINT)) {
            tags.add("flint");
        } else if (any(stack, Items.LEATHER, Items.RABBIT_HIDE)) {
            tags.add("leather");
        } else if (stack.is(Items.SADDLE)) {
            tags.add("saddle");
        } else if (stack.is(Items.CLAY_BALL)) {
            tags.add("clay");
        } else if (stack.is(Items.STONE_BRICKS)) {
            tags.add("stone_bricks");
        } else if (stack.is(Items.SHEARS)) {
            tags.add("shears");
        } else if (stack.is(ItemTags.WOOL)) {
            tags.add("wool");
        } else if (stack.is(Items.COMPOSTER)) {
            tags.add("composter");
        } else if (stack.is(Items.LECTERN)) {
            tags.add("lectern");
        } else if (any(stack, Items.CARVED_PUMPKIN, Items.PUMPKIN)) {
            tags.add("pumpkin");
        } else {
            tags.add("other");
        }
        return tags;
    }

    private static boolean any(ItemStack stack, Item... items) {
        for (Item item : items) {
            if (stack.is(item)) {
                return true;
            }
        }
        return false;
    }
}
