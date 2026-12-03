package com.pronemod;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import java.util.List;

/**
 * A marshmallow on a stick. Stand (or sit) by a lit campfire and hold right-click to roast it; let go to pull it
 * out. Too early and it's still raw, in the golden window it comes out golden brown, and hold on too long and
 * it catches fire. While you roast, a meter above the hotbar shows how it's going (see ClientProxy#roasting).
 */
public class ItemMarshmallow extends Item {
    /** Ticks over the fire before it turns golden, and before it catches fire. */
    public static final int GOLDEN_AT = 80;
    public static final int BURNS_AT = 140;
    /** How close (blocks, across) the campfire has to be to roast over it. */
    public static final double REACH = 3.0D;

    private static final int USE_TICKS = 72000;

    public ItemMarshmallow() {
        setMaxStackSize(16);
    }

    public static int roastTicks(int useTicksLeft) {
        return USE_TICKS - useTicksLeft;
    }

    @Override
    public int getMaxItemUseDuration(ItemStack stack) {
        return USE_TICKS;
    }

    /** No eating or blocking animation: you just hold it out. */
    @Override
    public EnumAction getItemUseAction(ItemStack stack) {
        return EnumAction.NONE;
    }

    /** Hold it over the fire. */
    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        PoseState state = PoseState.get(player);
        if (state != null && world.getTotalWorldTime() < state.roastBlockedUntil) {
            return stack; // one just went up in flames: give them a moment to let go of the button
        }
        if (nearFire(player)) {
            player.setItemInUse(stack, getMaxItemUseDuration(stack));
        } else if (!world.isRemote) {
            ProneMod.status(player, "item.pronemod.marshmallow.nofire");
        }
        return stack;
    }

    public static boolean nearFire(EntityPlayer player) {
        BlockPos fire = CampfireWarmth.nearestLitFire(player.worldObj, player.posX, player.posY, player.posZ);
        if (fire == null) {
            return false;
        }
        double dx = player.posX - (fire.getX() + 0.5D);
        double dz = player.posZ - (fire.getZ() + 0.5D);
        return dx * dx + dz * dz <= REACH * REACH;
    }

    /** Every tick over the fire: the client shows the meter; the server watches for it catching fire. */
    @Override
    public void onUsingTick(ItemStack stack, EntityPlayer player, int count) {
        int ticks = roastTicks(count);
        boolean away = ticks % 5 == 0 && !nearFire(player);
        if (ticks >= BURNS_AT) {
            blockRoasting(player);
        }
        if (player.worldObj.isRemote) {
            ProneMod.proxy.roasting(player, ticks, away);
            return;
        }
        // Walked away from the fire, or held on too long: either way it comes off the fire now
        if (ticks >= BURNS_AT || away) {
            player.stopUsingItem();
        }
    }

    /** Let go (or it caught fire, or you walked off): swap one marshmallow for however it turned out. */
    @Override
    public void onPlayerStoppedUsing(ItemStack stack, World world, EntityPlayer player, int timeLeft) {
        if (world.isRemote) {
            return;
        }
        int ticks = roastTicks(timeLeft);
        Item result;
        if (ticks >= BURNS_AT) {
            result = ProneMod.marshmallowBurnt;
            world.playSoundAtEntity(player, "fire.ignite", 0.8F, 0.9F + world.rand.nextFloat() * 0.2F);
            ProneMod.status(player, "item.pronemod.marshmallow.burnt");
        } else if (ticks >= GOLDEN_AT) {
            result = ProneMod.marshmallowGolden;
            world.playSoundAtEntity(player, "random.orb", 0.4F, 1.6F);
            player.triggerAchievement(ProneAchievements.goldenBrown);
            ProneMod.status(player, "item.pronemod.marshmallow.golden");
        } else {
            return; // not done yet: still raw, try again
        }
        give(player, stack, new ItemStack(result));
    }

    /** After one catches fire, a second's pause before the next goes on (both sides keep their own). */
    private static void blockRoasting(EntityPlayer player) {
        PoseState state = PoseState.get(player);
        if (state != null) {
            state.roastBlockedUntil = player.worldObj.getTotalWorldTime() + 20L;
        }
    }

    /** Takes one of the held stack and hands over the replacement (into the same slot if that was the last one). */
    static void give(EntityPlayer player, ItemStack held, ItemStack replacement) {
        if (!player.capabilities.isCreativeMode) {
            --held.stackSize;
        }
        int slot = player.inventory.currentItem;
        if (held.stackSize <= 0 && player.inventory.getStackInSlot(slot) == held) {
            player.inventory.setInventorySlotContents(slot, replacement);
        } else if (!player.inventory.addItemStackToInventory(replacement)) {
            EntityItem drop = player.dropPlayerItemWithRandomChoice(replacement, false);
            if (drop != null) {
                drop.setNoPickupDelay();
            }
        }
        player.inventoryContainer.detectAndSendChanges();
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        tooltip.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("item.pronemod.marshmallow.tip"));
    }
}
