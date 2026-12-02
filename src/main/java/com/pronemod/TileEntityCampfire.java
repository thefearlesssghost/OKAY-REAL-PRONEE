package com.pronemod;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.world.World;

import java.util.UUID;

/**
 * The food cooking on a campfire: up to 4 pieces, one on each corner of the top logs. Each cooks on its own
 * timer and pops off cooked. The server does the cooking; clients get the food (to draw it) and run the
 * smoke, sparks and sizzling (see ClientProxy#campfireTick).
 */
public class TileEntityCampfire extends TileEntity implements ITickable {
    public static final int SLOTS = 4;

    /** Where each piece sits on the logs, in model pixels, for a campfire facing north. */
    private static final float[][] SLOT_POS = {{4.5F, 3.0F}, {11.5F, 3.0F}, {11.5F, 13.0F}, {4.5F, 13.0F}};
    /** Height of the top of the logs. */
    public static final float GRILL_Y = 7.0F / 16.0F;

    private final ItemStack[] food = new ItemStack[SLOTS];
    private final int[] cookTime = new int[SLOTS];
    private final int[] cookTotal = new int[SLOTS];
    /** Who put each piece on, for the "Camp Cook" achievement. */
    private final String[] cook = new String[SLOTS];

    /** The cooked version, if this is raw food that cooks (anything the furnace turns into food). */
    public static ItemStack cookedResult(ItemStack raw) {
        if (raw == null || !(raw.getItem() instanceof ItemFood)) {
            return null;
        }
        ItemStack out = FurnaceRecipes.instance().getSmeltingResult(raw);
        return out != null && out.getItem() instanceof ItemFood ? out : null;
    }

    public ItemStack getFood(int slot) {
        return food[slot];
    }

    public boolean hasFood() {
        for (ItemStack stack : food) {
            if (stack != null) {
                return true;
            }
        }
        return false;
    }

    public boolean isLit() {
        return worldObj != null && BlockCampfire.isLit(worldObj.getBlockState(pos));
    }

    /** Which way the campfire was placed: 0 north, 1 east, 2 south, 3 west (the model's turn). */
    public int quarterTurns() {
        IBlockState state = worldObj == null ? null : worldObj.getBlockState(pos);
        if (state == null || !(state.getBlock() instanceof BlockCampfire)) {
            return 0;
        }
        switch (state.getValue(BlockCampfire.FACING)) {
            case EAST:
                return 1;
            case SOUTH:
                return 2;
            case WEST:
                return 3;
            default:
                return 0;
        }
    }

    /** A slot's position inside the block (0-1), turned the same way as the model. */
    public float[] slotPos(int slot) {
        float x = SLOT_POS[slot][0];
        float z = SLOT_POS[slot][1];
        for (int i = quarterTurns(); i > 0; i--) {
            float t = x;
            x = 16.0F - z;
            z = t;
        }
        return new float[]{x / 16.0F, z / 16.0F};
    }

    /** Server: lays one of the held food on the free slot nearest the player. */
    public boolean addFood(ItemStack held, EntityPlayer player) {
        int best = -1;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < SLOTS; i++) {
            if (food[i] != null) {
                continue;
            }
            float[] p = slotPos(i);
            double dx = pos.getX() + p[0] - player.posX;
            double dz = pos.getZ() + p[1] - player.posZ;
            if (dx * dx + dz * dz < bestDist) {
                bestDist = dx * dx + dz * dz;
                best = i;
            }
        }
        if (best < 0) {
            return false;
        }
        ItemStack one = held.copy();
        one.stackSize = 1;
        food[best] = one;
        cookTime[best] = 0;
        int ticks = ProneConfig.campfireCookSeconds * 20;
        cookTotal[best] = held.getItem() == ProneMod.rawBacon ? Math.max(1, ticks / 2) : ticks;
        cook[best] = player.getUniqueID().toString();
        float[] p = slotPos(best);
        worldObj.playSoundEffect(pos.getX() + p[0], pos.getY() + GRILL_Y, pos.getZ() + p[1],
                ProneMod.MODID + ":campfire.sizzle", 0.6F, 0.9F + worldObj.rand.nextFloat() * 0.2F);
        changed();
        return true;
    }

    @Override
    public void update() {
        if (worldObj.isRemote) {
            ProneMod.proxy.campfireTick(this);
            return;
        }
        if (!isLit()) {
            return;
        }
        boolean changed = false;
        for (int i = 0; i < SLOTS; i++) {
            if (food[i] != null && ++cookTime[i] >= cookTotal[i]) {
                serve(i);
                changed = true;
            }
        }
        if (changed) {
            changed();
        }
    }

    /** Done: the cooked food hops off the fire. */
    private void serve(int slot) {
        ItemStack cooked = cookedResult(food[slot]);
        float[] p = slotPos(slot);
        double x = pos.getX() + p[0];
        double y = pos.getY() + GRILL_Y + 0.1D;
        double z = pos.getZ() + p[1];
        if (cooked != null) {
            cooked = cooked.copy();
            cooked.stackSize = 1;
            EntityItem item = new EntityItem(worldObj, x, y, z, cooked);
            // a little hop outward, away from the flames
            item.motionX = (p[0] - 0.5D) * 0.12D;
            item.motionY = 0.2D;
            item.motionZ = (p[1] - 0.5D) * 0.12D;
            item.setDefaultPickupDelay();
            worldObj.spawnEntityInWorld(item);
            worldObj.playSoundEffect(x, y, z, "random.pop", 0.3F, 1.4F + worldObj.rand.nextFloat() * 0.3F);
            EntityPlayer chef = cook[slot] == null ? null : findPlayer(cook[slot]);
            if (chef != null) {
                chef.triggerAchievement(ProneAchievements.campCook);
            }
        }
        food[slot] = null;
        cookTime[slot] = 0;
        cook[slot] = null;
    }

    private EntityPlayer findPlayer(String uuid) {
        try {
            return worldObj.getPlayerEntityByUUID(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Server: everything on the fire falls off as it is (the fire was put out or broken). */
    public void dropAll() {
        if (worldObj == null || worldObj.isRemote) {
            return;
        }
        boolean any = false;
        for (int i = 0; i < SLOTS; i++) {
            if (food[i] != null) {
                float[] p = slotPos(i);
                EntityItem item = new EntityItem(worldObj, pos.getX() + p[0], pos.getY() + GRILL_Y + 0.1D,
                        pos.getZ() + p[1], food[i]);
                item.setDefaultPickupDelay();
                worldObj.spawnEntityInWorld(item);
                food[i] = null;
                cook[i] = null;
                any = true;
            }
        }
        if (any) {
            changed();
        }
    }

    private void changed() {
        markDirty();
        worldObj.markBlockForUpdate(pos);
    }

    // ---- saving and syncing --------------------------------------------------------------------

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        readFood(tag);
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        writeFood(tag, true);
    }

    private void readFood(NBTTagCompound tag) {
        for (int i = 0; i < SLOTS; i++) {
            food[i] = null;
            cook[i] = null;
        }
        NBTTagList list = tag.getTagList("Food", 10);
        for (int n = 0; n < list.tagCount(); n++) {
            NBTTagCompound entry = list.getCompoundTagAt(n);
            int slot = entry.getByte("Slot");
            if (slot >= 0 && slot < SLOTS) {
                food[slot] = ItemStack.loadItemStackFromNBT(entry);
                cookTime[slot] = entry.getInteger("CookTime");
                cookTotal[slot] = entry.getInteger("CookTotal");
                cook[slot] = entry.hasKey("Cook") ? entry.getString("Cook") : null;
            }
        }
    }

    private void writeFood(NBTTagCompound tag, boolean everything) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < SLOTS; i++) {
            if (food[i] == null) {
                continue;
            }
            NBTTagCompound entry = new NBTTagCompound();
            entry.setByte("Slot", (byte) i);
            food[i].writeToNBT(entry);
            if (everything) {
                entry.setInteger("CookTime", cookTime[i]);
                entry.setInteger("CookTotal", cookTotal[i]);
                if (cook[i] != null) {
                    entry.setString("Cook", cook[i]);
                }
            }
            list.appendTag(entry);
        }
        tag.setTag("Food", list);
    }

    /** Clients only need to know what's on the fire, to draw it. */
    @Override
    public Packet<?> getDescriptionPacket() {
        NBTTagCompound tag = new NBTTagCompound();
        writeFood(tag, false);
        return new S35PacketUpdateTileEntity(pos, 0, tag);
    }

    @Override
    public void onDataPacket(NetworkManager net, S35PacketUpdateTileEntity packet) {
        readFood(packet.getNbtCompound());
    }

    /** Keep the cooking (and this tile entity) when the fire is lit or put out; only the block changing ends it. */
    @Override
    public boolean shouldRefresh(World world, BlockPos pos, IBlockState oldState, IBlockState newState) {
        return oldState.getBlock() != newState.getBlock();
    }

    /** The food sits on top of the logs, a little above the block's 7px-high box. */
    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return new AxisAlignedBB(pos, pos.add(1, 1, 1));
    }
}
