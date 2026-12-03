package com.pronemod;

import com.google.common.base.Predicate;
import com.pronemod.dialogue.DialogueBank;
import com.pronemod.dialogue.DialogueLine;
import com.pronemod.dialogue.DialogueSelector;
import com.pronemod.dialogue.Facts;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.EntityAIAvoidEntity;
import net.minecraft.entity.monster.EntityIronGolem;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.passive.EntityHorse;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemHoe;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Greet and Antagonize. Look at a villager and press the Greet or Antagonize key: you say a line that fits
 * what you're doing (in chat, to everyone nearby), and a moment later the villager answers what you said, in
 * a way that fits how they feel about you. Server side; the lines and the picking are in the dialogue package.
 */
public class VillagerChat {
    /** How far away (blocks) you can talk to a villager, and how far away others hear it. */
    public static final double TALK_RANGE = 8.0D;
    public static final double HEAR_RANGE = 24.0D;
    /** Ticks between conversations for one player, and before the villager answers. */
    public static final int COOLDOWN = 30;
    public static final int REPLY_DELAY = 25;

    private static DialogueSelector selector;
    private static final Random RAND = new Random();
    private static final List<Pending> pending = new ArrayList<Pending>();

    /** A villager about to answer. */
    private static final class Pending {
        final EntityVillager villager;
        final EntityPlayer player;
        final String text;
        final String mood;
        final boolean antagonized;
        int ticks = REPLY_DELAY;

        Pending(EntityVillager villager, EntityPlayer player, String text, String mood, boolean antagonized) {
            this.villager = villager;
            this.player = player;
            this.text = text;
            this.mood = mood;
            this.antagonized = antagonized;
        }
    }

    /** Reads assets/pronemod/dialogue/lines.txt from the mod jar. */
    public static void load(Logger log) {
        InputStream in = VillagerChat.class.getResourceAsStream("/assets/pronemod/dialogue/lines.txt");
        if (in == null) {
            log.error("Couldn't find the villager dialogue lines; Greet and Antagonize are off");
            return;
        }
        try {
            DialogueBank bank = DialogueBank.load(in);
            for (String error : bank.errors) {
                log.warn("Villager dialogue, line " + error);
            }
            selector = new DialogueSelector(bank);
            log.info("Loaded " + bank.lines.size() + " villager dialogue lines");
        } catch (Exception e) {
            log.error("Couldn't read the villager dialogue lines", e);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    // ---- talking --------------------------------------------------------------------------------

    /** Server: the player greeted (or antagonized) this villager. */
    public static void talk(EntityPlayer player, EntityVillager villager, boolean antagonize) {
        if (selector == null || !ProneConfig.villagerChat || !villager.isEntityAlive() || !player.isEntityAlive()
                || player.getDistanceSqToEntity(villager) > (TALK_RANGE + 2.0D) * (TALK_RANGE + 2.0D)) {
            return;
        }
        World world = player.worldObj;
        long now = world.getTotalWorldTime();
        PoseState state = PoseState.get(player);
        if (state != null) {
            if (now - state.lastTalk < COOLDOWN) {
                return;
            }
            state.lastTalk = now;
        }
        VillagerMemory memory = VillagerMemory.get(villager);
        if (memory == null) {
            return;
        }
        boolean firstMeeting = !memory.knows(player);
        VillagerMemory.Opinion opinion = memory.opinion(player, now);

        // What you say depends on how they felt about you before you said it (that's when you'd apologize)
        Facts facts = facts(player, villager, opinion, firstMeeting, now);
        DialogueLine said = selector.pickPlayerLine(facts, antagonize ? "antagonize" : "greet", RAND,
                state == null ? null : state.recentLines);
        if (said == null) {
            return;
        }
        if (state != null) {
            state.rememberLine(said.id);
        }

        // ...and how they answer depends on how they feel after hearing it
        String before = VillagerMemory.mood(opinion.score);
        if (antagonize) {
            VillagerMemory.change(opinion, -2);
        } else if (said.topic().equals("apology")) {
            VillagerMemory.apologized(opinion, now);
        } else {
            VillagerMemory.greeted(opinion, now);
        }
        if (!ProneConfig.villagerGrudges && opinion.score < 0) {
            opinion.score = 0; // grudges off: they can still like you, never hold it against you
        }
        String mood = VillagerMemory.mood(opinion.score);
        facts = facts(player, villager, opinion, firstMeeting, now);
        facts.get("mood").clear();
        facts.add("mood", mood);

        DialogueLine reply = selector.pickReply(facts, said, RAND, memory.recentLines);
        if (reply == null) {
            return;
        }
        memory.remember(reply.id);

        say(world, villager, player.getDisplayName(), fill(said.text, player, villager), false);
        villager.getNavigator().clearPathEntity();
        villager.getLookHelper().setLookPositionWithEntity(player, 30.0F, 30.0F);
        pending.add(new Pending(villager, player, fill(reply.text, player, villager), mood, antagonize));

        if (mood.equals("friendly") && !before.equals("friendly")) {
            player.triggerAchievement(ProneAchievements.goodNeighbor);
        }
        if (mood.equals("furious") && !before.equals("furious")) {
            player.triggerAchievement(ProneAchievements.runOutOfTown);
        }
    }

    /** Server tick: villagers whose turn it is answer. */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || pending.isEmpty()) {
            return;
        }
        Iterator<Pending> it = pending.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (!p.villager.isEntityAlive()) {
                it.remove();
                continue;
            }
            if (!p.mood.equals("furious")) {
                p.villager.getLookHelper().setLookPositionWithEntity(p.player, 30.0F, 30.0F);
            }
            if (--p.ticks > 0) {
                continue;
            }
            it.remove();
            answer(p);
        }
    }

    private static void answer(Pending p) {
        EntityVillager v = p.villager;
        World world = v.worldObj;
        say(world, v, villagerName(v), p.text, true);
        float pitch = (v.isChild() ? 1.5F : 1.0F) + (RAND.nextFloat() - RAND.nextFloat()) * 0.2F;
        String sound;
        if (p.mood.equals("furious")) {
            sound = "mob.villager.hit";
            world.setEntityState(v, (byte) 13);
        } else if (p.antagonized || p.mood.equals("annoyed")) {
            sound = "mob.villager.no";
            world.setEntityState(v, (byte) 13);
        } else {
            sound = p.mood.equals("friendly") ? "mob.villager.yes" : "mob.villager.idle";
            if (p.mood.equals("friendly")) {
                world.setEntityState(v, (byte) 14);
            }
        }
        world.playSoundAtEntity(v, sound, 1.0F, pitch);
    }

    /** A line in chat for everyone within earshot, in the usual "<Name> text" form. */
    private static void say(World world, Entity speaker, IChatComponent name, String text, boolean villager) {
        IChatComponent line = new ChatComponentTranslation("chat.type.text", name, new ChatComponentText(text));
        for (EntityPlayer p : world.playerEntities) {
            if (p instanceof EntityPlayerMP && p.getDistanceSqToEntity(speaker) <= HEAR_RANGE * HEAR_RANGE) {
                p.addChatMessage(line);
            }
        }
    }

    /** The villager's name tag if it has one, otherwise its job ("Farmer", "Librarian"...), in green. */
    private static IChatComponent villagerName(EntityVillager v) {
        IChatComponent name = v.getDisplayName().createCopy();
        name.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.GREEN));
        return name;
    }

    private static String fill(String text, EntityPlayer player, EntityVillager villager) {
        return text.replace("{player}", player.getName());
    }

    // ---- refusing to trade, running away, seeing you hit someone -----------------------------

    /** Right-clicking a villager that's annoyed with you: no shop, just a few words. */
    @SubscribeEvent
    public void onInteract(EntityInteractEvent event) {
        if (!(event.target instanceof EntityVillager) || event.entityPlayer.worldObj.isRemote
                || !ProneConfig.villagerChat) {
            return;
        }
        EntityVillager villager = (EntityVillager) event.target;
        EntityPlayer player = event.entityPlayer;
        VillagerMemory memory = VillagerMemory.get(villager);
        if (memory == null || villager.isChild()) {
            return;
        }
        long now = player.worldObj.getTotalWorldTime();
        ItemStack held = player.getHeldItem();
        if (held != null && (held.getItem() == Items.spawn_egg || held.getItem() == Items.name_tag)) {
            return;
        }
        String mood = memory.moodToward(player, now);
        if (ProneConfig.villagerGrudges && (mood.equals("annoyed") || mood.equals("furious"))) {
            event.setCanceled(true);
            if (selector != null && now - memory.lastRefusal >= 40L) {
                memory.lastRefusal = now;
                Facts facts = facts(player, villager, memory.opinion(player, now), false, now);
                DialogueLine line = selector.pickRefusal(facts, RAND, memory.recentLines);
                if (line != null) {
                    memory.remember(line.id);
                    player.addChatMessage(new ChatComponentTranslation("chat.type.text", villagerName(villager),
                            new ChatComponentText(fill(line.text, player, villager))));
                    player.worldObj.playSoundAtEntity(villager, "mob.villager.no", 1.0F, 1.0F);
                    player.worldObj.setEntityState(villager, (byte) 13);
                }
            }
            return;
        }
        VillagerMemory.shopped(memory.opinion(player, now), now);
    }

    /** Villagers run from players they're furious with. */
    @SubscribeEvent
    public void onJoin(EntityJoinWorldEvent event) {
        if (!(event.entity instanceof EntityVillager) || event.world.isRemote) {
            return;
        }
        final EntityVillager villager = (EntityVillager) event.entity;
        final VillagerMemory memory = VillagerMemory.get(villager);
        if (memory == null || memory.fleeTaskAdded) {
            return;
        }
        memory.fleeTaskAdded = true;
        villager.tasks.addTask(1, new EntityAIAvoidEntity<EntityPlayer>(villager, EntityPlayer.class,
                new Predicate<EntityPlayer>() {
                    @Override
                    public boolean apply(EntityPlayer player) {
                        return ProneConfig.villagerChat && ProneConfig.villagerGrudges && player != null
                                && memory.moodToward(player, villager.worldObj.getTotalWorldTime()).equals("furious");
                    }
                }, 12.0F, 0.6D, 0.75D));
    }

    @SubscribeEvent
    public void onConstructing(EntityEvent.EntityConstructing event) {
        if (event.entity instanceof EntityVillager && event.entity.getExtendedProperties(VillagerMemory.KEY) == null) {
            event.entity.registerExtendedProperties(VillagerMemory.KEY, new VillagerMemory());
        }
    }

    /** Hitting a villager: it remembers, and so does every villager that saw it happen. */
    @SubscribeEvent
    public void onAttack(LivingAttackEvent event) {
        if (!(event.entityLiving instanceof EntityVillager) || event.entityLiving.worldObj.isRemote
                || !(event.source.getEntity() instanceof EntityPlayer) || !ProneConfig.villagerChat) {
            return;
        }
        EntityVillager victim = (EntityVillager) event.entityLiving;
        EntityPlayer player = (EntityPlayer) event.source.getEntity();
        long now = victim.worldObj.getTotalWorldTime();
        AxisAlignedBB around = victim.getEntityBoundingBox().expand(16.0D, 8.0D, 16.0D);
        for (EntityVillager v : victim.worldObj.getEntitiesWithinAABB(EntityVillager.class, around)) {
            VillagerMemory memory = VillagerMemory.get(v);
            if (memory == null || (v != victim && !v.canEntityBeSeen(victim))) {
                continue;
            }
            VillagerMemory.Opinion o = memory.opinion(player, now);
            VillagerMemory.change(o, v == victim ? -5 : -3);
            VillagerMemory.witnessed(o, now);
        }
    }

    // ---- what's true right now ----------------------------------------------------------------

    static Facts facts(EntityPlayer player, EntityVillager villager, VillagerMemory.Opinion opinion,
                       boolean firstMeeting, long now) {
        World world = player.worldObj;
        Facts f = new Facts();
        f.add("mood", VillagerMemory.mood(opinion.score));
        f.add("age", villager.isChild() ? "baby" : "adult");
        f.add("job", job(villager));
        f.add("held", held(player.getHeldItem()));

        Pose pose = PoseState.poseOf(player);
        if (pose == Pose.PRONE) {
            f.add("state", "prone");
        } else if (pose == Pose.SITTING || pose == Pose.LYING) {
            f.add("state", "sitting");
        }
        if (player.ridingEntity instanceof EntitySeat) {
            f.add("state", "seated");
        }
        if ((f.has("state", "seated") || f.has("state", "sitting"))
                && CampfireWarmth.nearestLitFire(world, player.posX, player.posY, player.posZ) != null) {
            f.add("state", "by_campfire");
        }
        if (player.ridingEntity instanceof EntityHorse || player.ridingEntity instanceof EntityPig) {
            f.add("state", "mounted");
        }
        if (player.isSneaking()) {
            f.add("state", "sneaking");
        }
        if (player.getHealth() <= 6.0F) {
            f.add("state", "low_health");
        }
        if (player.getFoodStats().getFoodLevel() <= 6) {
            f.add("state", "hungry");
        }
        if (player.isBurning()) {
            f.add("state", "burning");
        }
        if (player.isWet()) {
            f.add("state", "wet");
        }
        armor(player, f);

        f.add("time", world.isDaytime() ? "day" : "night");
        if (world.isThundering()) {
            f.add("weather", "rain").add("weather", "thunder");
        } else {
            f.add("weather", world.isRaining() ? "rain" : "clear");
        }
        AxisAlignedBB around = villager.getEntityBoundingBox();
        if (!world.getEntitiesWithinAABB(EntityZombie.class, around.expand(12.0D, 6.0D, 12.0D)).isEmpty()) {
            f.add("near", "zombie");
        }
        if (!world.getEntitiesWithinAABB(EntityIronGolem.class, around.expand(16.0D, 8.0D, 16.0D)).isEmpty()) {
            f.add("near", "golem");
        }
        if (firstMeeting) {
            f.add("history", "first_meeting");
        }
        if (VillagerMemory.shoppedRecently(opinion, now)) {
            f.add("history", "shopped");
        }
        if (VillagerMemory.witnessedRecently(opinion, now)) {
            f.add("history", "witnessed");
        }
        return f;
    }

    private static String job(EntityVillager v) {
        switch (v.getProfession()) {
            case 1:
                return "librarian";
            case 2:
                return "priest";
            case 3:
                return "blacksmith";
            case 4:
                return "butcher";
            default:
                return "farmer";
        }
    }

    private static void armor(EntityPlayer player, Facts f) {
        int worn = 0;
        int diamond = 0;
        for (int slot = 0; slot < 4; slot++) {
            ItemStack piece = player.getCurrentArmor(slot);
            if (piece == null) {
                continue;
            }
            worn++;
            if (piece.getItem() instanceof ItemArmor
                    && ((ItemArmor) piece.getItem()).getArmorMaterial() == ItemArmor.ArmorMaterial.DIAMOND) {
                diamond++;
            }
            if (slot == 3 && piece.getItem() == Item.getItemFromBlock(Blocks.pumpkin)) {
                f.add("state", "pumpkin_head");
            }
        }
        if (worn == 0) {
            f.add("state", "no_armor");
        } else if (diamond >= 3) {
            f.add("state", "diamond_armor");
        }
    }

    /** Sorts what you're holding into the groups the lines talk about. */
    static String held(ItemStack stack) {
        if (stack == null) {
            return "none";
        }
        Item i = stack.getItem();
        if (i == ProneMod.burger || i == ProneMod.baconBurger) {
            return "burger";
        }
        if (i == ProneMod.cookedBacon) {
            return "bacon";
        }
        if (i == ProneMod.rawBacon) {
            return "meat_raw";
        }
        if (i == ProneMod.marshmallow) {
            return "marshmallow";
        }
        if (i == ProneMod.marshmallowGolden) {
            return "marshmallow_golden";
        }
        if (i == ProneMod.marshmallowBurnt) {
            return "marshmallow_burnt";
        }
        if (i == ProneMod.kitchenKnife) {
            return "knife";
        }
        if (i == Items.cooked_porkchop || i == Items.cooked_beef || i == Items.cooked_chicken
                || i == Items.cooked_mutton || i == Items.cooked_rabbit) {
            return "meat_cooked";
        }
        if (i == Items.porkchop || i == Items.beef || i == Items.chicken || i == Items.mutton || i == Items.rabbit) {
            return "meat_raw";
        }
        if (i == Items.rotten_flesh) {
            return "rotten_flesh";
        }
        if (i instanceof ItemSword) {
            return "sword";
        }
        if (i instanceof ItemBow) {
            return "bow";
        }
        if (i instanceof ItemAxe) {
            return "axe";
        }
        if (i instanceof ItemPickaxe) {
            return "pickaxe";
        }
        if (i instanceof ItemHoe) {
            return "hoe";
        }
        if (i instanceof ItemFishingRod) {
            return "fishing_rod";
        }
        if (i == Item.getItemFromBlock(Blocks.tnt) || i == Items.flint_and_steel || i == Items.fire_charge) {
            return "explosive";
        }
        if (i == Items.emerald) {
            return "emerald";
        }
        if (i == Items.diamond) {
            return "diamond";
        }
        if (i == Items.gold_ingot || i == Items.gold_nugget) {
            return "gold";
        }
        if (i == Items.golden_apple) {
            return "golden_apple";
        }
        if (i == Item.getItemFromBlock(Blocks.red_flower) || i == Item.getItemFromBlock(Blocks.yellow_flower)) {
            return "flower";
        }
        if (i == Items.bread || i == Items.wheat) {
            return "bread";
        }
        if (i == Items.cake) {
            return "cake";
        }
        if (i == Items.cookie || i == Items.pumpkin_pie) {
            return "sweets";
        }
        if (i == Items.book || i == Items.writable_book || i == Items.written_book || i == Items.enchanted_book) {
            return "book";
        }
        if (i == Items.potionitem) {
            return "potion";
        }
        if (i == Items.map || i == Items.filled_map || i == Items.compass || i == Items.clock) {
            return "map";
        }
        if (i == Items.fish || i == Items.cooked_fish) {
            return "fish";
        }
        if (i == Items.egg) {
            return "egg";
        }
        if (i == Item.getItemFromBlock(Blocks.torch)) {
            return "torch";
        }
        if (i == Items.milk_bucket) {
            return "milk";
        }
        return "other";
    }
}
