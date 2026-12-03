package com.pronemod;

import net.minecraft.block.state.IBlockState;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import java.util.List;

/**
 * A marshmallow on a stick. Hold right-click while pointing it at a lit campfire, and let go when it's golden:
 * it starts to smoke when it's ready, and catches fire if you leave it in too long. Roasted ones are eaten
 * like any other food; a golden one gives a short sugar rush.
 *
 * Damage values: 0 raw, 1 golden, 2 burnt. Nothing about the stack changes while you're holding it out (a
 * changing stack would cancel the hold on the client); the result is decided when you let go.
 */
public class ItemMarshmallow extends Item {
    public static final int RAW = 0;
    public static final int GOLDEN = 1;
    public static final int BURNT = 2;
    private static final String[] SUFFIX = {"", "_golden", "_burnt"};

    /** Ticks over the fire before it's golden, and before it catches fire. */
    private static final int GOLDEN_AT = 60;
    private static final int BURNS_AT = 110;
    private static final int HOLD = 72000;
    private static final double REACH = 3.5D;

    public ItemMarshmallow() {
        setHasSubtypes(true);
        setMaxDamage(0);
        setMaxStackSize(16);
    }

    private static int kind(ItemStack stack) {
        int meta = stack.getMetadata();
        return meta >= 0 && meta < SUFFIX.length ? meta : RAW;
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return super.getUnlocalizedName() + SUFFIX[kind(stack)];
    }

    @Override
    public void getSubItems(Item item, CreativeTabs tab, List<ItemStack> items) {
        for (int i = 0; i < SUFFIX.length; i++) {
            items.add(new ItemStack(item, 1, i));
        }
    }

    @Override
    public EnumAction getItemUseAction(ItemStack stack) {
        // Raw: just hold it out over the fire
        return kind(stack) == RAW ? EnumAction.NONE : EnumAction.EAT;
    }

    @Override
    public int getMaxItemUseDuration(ItemStack stack) {
        return kind(stack) == RAW ? HOLD : 24;
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (kind(stack) == RAW) {
            if (overLitFire(world, player)) {
                player.setItemInUse(stack, getMaxItemUseDuration(stack));
            } else if (!world.isRemote) {
                ProneMod.status(player, "item.pronemod.marshmallow.needfire");
            }
        } else if (player.canEat(kind(stack) == GOLDEN)) {
            player.setItemInUse(stack, getMaxItemUseDuration(stack));
        }
        return stack;
    }

    private boolean overLitFire(World world, EntityPlayer player) {
        MovingObjectPosition hit = getMovingObjectPositionFromPlayer(world, player, false);
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            return false;
        }
        IBlockState state = world.getBlockState(hit.getBlockPos());
        return state.getBlock() == ProneMod.campfire && BlockCampfire.isLit(state)
                && player.getDistanceSq(hit.getBlockPos().getX() + 0.5D, hit.getBlockPos().getY() + 0.5D,
                hit.getBlockPos().getZ() + 0.5D) <= REACH * REACH;
    }

    /** Client: smoke once it's ready, flames once it's burning. */
    @Override
    public void onUsingTick(ItemStack stack, EntityPlayer player, int count) {
        World world = player.worldObj;
        if (!world.isRemote || kind(stack) != RAW) {
            return;
        }
        int ticks = HOLD - count;
        Vec3 look = player.getLook(1.0F);
        double x = player.posX + look.xCoord * 1.1D;
        double y = player.posY + player.getEyeHeight() + look.yCoord * 1.1D - 0.1D;
        double z = player.posZ + look.zCoord * 1.1D;
        if (ticks == GOLDEN_AT) {
            world.playSound(x, y, z, "random.orb", 0.25F, 1.8F, false);
        }
        if (ticks >= BURNS_AT) {
            world.spawnParticle(EnumParticleTypes.FLAME, x, y, z, 0.0D, 0.02D, 0.0D);
            if (world.rand.nextInt(3) == 0) {
                world.spawnParticle(EnumParticleTypes.SMOKE_LARGE, x, y + 0.1D, z, 0.0D, 0.03D, 0.0D);
            }
        } else if (ticks >= GOLDEN_AT && world.rand.nextInt(4) == 0) {
            world.spawnParticle(EnumParticleTypes.SMOKE_NORMAL, x, y + 0.05D, z, 0.0D, 0.02D, 0.0D);
        }
    }

    /** Let go: golden if your timing was right, burnt if you left it in too long, still raw if you pulled it early. */
    @Override
    public void onPlayerStoppedUsing(ItemStack stack, World world, EntityPlayer player, int timeLeft) {
        if (world.isRemote || kind(stack) != RAW) {
            return;
        }
        int ticks = HOLD - timeLeft;
        if (ticks < GOLDEN_AT) {
            ProneMod.status(player, "item.pronemod.marshmallow.early");
            return;
        }
        boolean golden = ticks < BURNS_AT;
        ItemStack roasted = new ItemStack(this, 1, golden ? GOLDEN : BURNT);
        if (golden) {
            world.playSoundAtEntity(player, "random.pop", 0.4F, 1.4F);
            player.triggerAchievement(ProneAchievements.goldenBrown);
        } else {
            world.playSoundAtEntity(player, "random.fizz", 0.5F, 1.0F);
        }
        if (!player.capabilities.isCreativeMode) {
            stack.stackSize--;
        }
        if (stack.stackSize <= 0) {
            player.inventory.setInventorySlotContents(player.inventory.currentItem, roasted);
        } else if (!player.inventory.addItemStackToInventory(roasted)) {
            player.dropPlayerItemWithRandomChoice(roasted, false);
        }
    }

    @Override
    public ItemStack onItemUseFinish(ItemStack stack, World world, EntityPlayer player) {
        int kind = kind(stack);
        if (kind == RAW) {
            return stack;
        }
        if (!player.capabilities.isCreativeMode) {
            stack.stackSize--;
        }
        player.getFoodStats().addStats(kind == GOLDEN ? 4 : 2, kind == GOLDEN ? 0.6F : 0.1F);
        world.playSoundAtEntity(player, "random.burp", 0.5F, world.rand.nextFloat() * 0.1F + 0.9F);
        if (kind == GOLDEN && !world.isRemote) {
            player.addPotionEffect(new PotionEffect(Potion.moveSpeed.id, 15 * 20, 0));
        }
        return stack;
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        tooltip.add(EnumChatFormatting.GRAY
                + StatCollector.translateToLocal("item.pronemod.marshmallow" + SUFFIX[kind(stack)] + ".tip"));
    }
}
