package com.pronemod;

import com.pronemod.network.MessageHello;
import com.pronemod.network.MessageSyncPose;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Random;

/** Events that run on both sides; the server-side logic lives here. */
public class CommonEvents {

    @SubscribeEvent
    public void onEntityConstructing(EntityEvent.EntityConstructing event) {
        if (event.entity instanceof EntityPlayer && PoseState.get((EntityPlayer) event.entity) == null) {
            event.entity.registerExtendedProperties(PoseState.KEY, new PoseState());
        }
    }

    /** Server: work out each player's pose every tick and tell everyone when it changes. */
    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || event.player.worldObj.isRemote) {
            return;
        }
        EntityPlayer player = event.player;
        PoseState state = PoseState.get(player);
        if (state == null) {
            return;
        }
        PoseLogic.tickRequest(player, state, false);
        Pose pose = PoseLogic.target(player, state);
        if (PoseLogic.apply(player, state, pose)) {
            broadcast(player, state);
            if (pose == Pose.PRONE) {
                player.triggerAchievement(ProneAchievements.getDown);
            }
        }
        if (state.pose != Pose.PRONE) {
            state.crawled = 0.0D; // "without getting up"
        } else if (state.crawled < ProneAchievements.CRAWL_DISTANCE) {
            double dx = player.posX - player.prevPosX;
            double dz = player.posZ - player.prevPosZ;
            state.crawled += Math.min(1.0D, Math.sqrt(dx * dx + dz * dz));
            if (state.crawled >= ProneAchievements.CRAWL_DISTANCE) {
                player.triggerAchievement(ProneAchievements.armyCrawl);
            }
        }
    }

    /**
     * A stack of burgers taller than a block pokes into the space above it, so you can't build there
     * (anything else that ends up there squashes the top off; see BlockBurger).
     */
    @SubscribeEvent
    public void onPlace(BlockEvent.PlaceEvent event) {
        IBlockState below = event.world.getBlockState(event.pos.down());
        if (below.getBlock() instanceof BlockBurger && ((BlockBurger) below.getBlock()).isTall()) {
            event.setCanceled(true);
            ProneMod.status(event.player, "burger.pronemod.blocked");
        }
    }

    /** "Bring Home the Bacon" and "Sizzle" are for picking the bacon up, like vanilla's "Getting Wood". */
    @SubscribeEvent
    public void onPickup(net.minecraftforge.fml.common.gameevent.PlayerEvent.ItemPickupEvent event) {
        Item item = event.pickedUp.getEntityItem().getItem();
        if (item == ProneMod.rawBacon) {
            event.player.triggerAchievement(ProneAchievements.bacon);
        } else if (item == ProneMod.cookedBacon) {
            event.player.triggerAchievement(ProneAchievements.sizzle);
        }
    }

    @SubscribeEvent
    public void onSmelted(net.minecraftforge.fml.common.gameevent.PlayerEvent.ItemSmeltedEvent event) {
        if (event.smelting != null && event.smelting.getItem() == ProneMod.cookedBacon) {
            event.player.triggerAchievement(ProneAchievements.sizzle);
        }
    }

    /** Server: when someone comes into view, tell the viewer what pose that player is in. */
    @SubscribeEvent
    public void onStartTracking(PlayerEvent.StartTracking event) {
        Entity target = event.target;
        if (target instanceof EntityPlayer && event.entityPlayer instanceof EntityPlayerMP) {
            PoseState state = PoseState.get((EntityPlayer) target);
            if (state != null && state.pose != Pose.STANDING) {
                ProneMod.network.sendTo(
                        new MessageSyncPose(target.getEntityId(), state.pose, state.bodyYaw, false),
                        (EntityPlayerMP) event.entityPlayer);
            }
        }
    }

    /**
     * Server: let the client know poses are allowed here. If the player logged out in a crawl space,
     * start them prone so they don't suffocate.
     */
    @SubscribeEvent
    public void onLogin(net.minecraftforge.fml.common.gameevent.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) {
            return;
        }
        EntityPlayerMP player = (EntityPlayerMP) event.player;
        ProneMod.network.sendTo(MessageHello.fromConfig(), player);

        PoseState state = PoseState.get(player);
        if (state != null && !player.isRiding() && !PoseLogic.fits(player, Pose.STANDING.height)) {
            PoseLogic.apply(player, state, Pose.PRONE);
            ProneMod.network.sendTo(new MessageSyncPose(player.getEntityId(), Pose.PRONE, 0.0F, true), player);
            broadcast(player, state);
        }
    }

    /** Pigs killed with the kitchen knife have a 60% chance (configurable) to drop 1-2 rashers (more with Looting). */
    @SubscribeEvent
    public void onLivingDrops(LivingDropsEvent event) {
        EntityLivingBase pig = event.entityLiving;
        if (!(pig instanceof EntityPig) || pig.worldObj.isRemote || event.source == null) {
            return;
        }
        Entity killer = event.source.getEntity();
        if (!(killer instanceof EntityPlayer)) {
            return;
        }
        ItemStack held = ((EntityPlayer) killer).getHeldItem();
        if (held == null || held.getItem() != ProneMod.kitchenKnife) {
            return;
        }
        Random rand = pig.getRNG();
        if (rand.nextFloat() >= ProneConfig.baconChance) {
            return;
        }
        int count = 1 + rand.nextInt(2 + event.lootingLevel);
        // A pig that was on fire drops it ready-cooked, like vanilla pork
        Item bacon = pig.isBurning() ? ProneMod.cookedBacon : ProneMod.rawBacon;
        EntityItem drop = new EntityItem(pig.worldObj, pig.posX, pig.posY + 0.5D, pig.posZ, new ItemStack(bacon, count));
        drop.setDefaultPickupDelay();
        event.drops.add(drop);
    }

    private static void broadcast(EntityPlayer player, PoseState state) {
        ProneMod.network.sendToDimension(
                new MessageSyncPose(player.getEntityId(), state.pose, state.bodyYaw, false), player.dimension);
    }
}
