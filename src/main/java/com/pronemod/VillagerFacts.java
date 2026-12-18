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
 * What's true right now, as dialogue tags: how a villager sees the player (mood, history, what the neighbours
 * say), what the player is holding and doing, the weather, time, who's nearby. Split out of VillagerChat.
 */
final class VillagerFacts {
    private VillagerFacts() {
    }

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
            if (convo.asked != null && now < convo.askedUntil) {
                f.add("asked", convo.asked);
            }
        }
        f.add("age", villager.isBaby() ? "baby" : "adult");
        f.add("job", job(villager));
        if (villager instanceof ShadyVillager shady) {
            f.add("dealer", shady.typeName());
        }
        String chase = VillagerChat.chaseOf(player, villager, now);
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

    static void armor(Player player, Facts f) {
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

    static boolean any(ItemStack stack, Item... items) {
        for (Item item : items) {
            if (stack.is(item)) {
                return true;
            }
        }
        return false;
    }
}
