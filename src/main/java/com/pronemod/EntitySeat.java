package com.pronemod;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.IEntityAdditionalSpawnData;

/**
 * The invisible thing you ride while sitting on stairs or a slab. It sits on the seat surface, never moves,
 * and goes away as soon as nobody is on it. Sneak (or jump) to get up.
 *
 * It's only ever saved as part of the player riding it (so logging out seated puts you back on your seat),
 * never on its own in the world.
 */
public class EntitySeat extends Entity implements IEntityAdditionalSpawnData {
    private BlockPos seatBlock = BlockPos.ORIGIN;
    private int emptyTicks;

    public EntitySeat(World world) {
        super(world);
        setSize(0.25F, 0.25F);
        noClip = true;
    }

    public EntitySeat(World world, SeatLogic.Seat seat) {
        this(world);
        seatBlock = seat.pos;
        setLocationAndAngles(seat.x, seat.y, seat.z, seat.yaw, 0.0F);
    }

    public BlockPos getSeatBlock() {
        return seatBlock;
    }

    @Override
    protected void entityInit() {
    }

    @Override
    public double getMountedYOffset() {
        return SeatLogic.RIDER_Y_OFFSET;
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (worldObj.isRemote) {
            return;
        }
        Entity rider = riddenByEntity;
        if (rider == null) {
            if (++emptyTicks > 1) {
                setDead();
            }
            return;
        }
        emptyTicks = 0;
        if (!(rider instanceof EntityPlayer) || !SeatLogic.stillThere(worldObj, seatBlock, (EntityPlayer) rider)) {
            // The stairs were broken or changed: stand up where you are
            SeatLogic.standUp(rider);
            setDead();
        } else if (rider.isSneaking()) {
            // Vanilla would get you off too, right after this, but it picks a random spot to put you
            SeatLogic.standUp(rider);
        }
    }

    /** Never saved with the world on its own; it only comes back as the thing a saved player was riding. */
    @Override
    public boolean writeToNBTOptional(NBTTagCompound compound) {
        return false;
    }

    @Override
    protected void readEntityFromNBT(NBTTagCompound compound) {
        seatBlock = new BlockPos(compound.getInteger("SeatX"), compound.getInteger("SeatY"), compound.getInteger("SeatZ"));
    }

    @Override
    protected void writeEntityToNBT(NBTTagCompound compound) {
        compound.setInteger("SeatX", seatBlock.getX());
        compound.setInteger("SeatY", seatBlock.getY());
        compound.setInteger("SeatZ", seatBlock.getZ());
    }

    /** The spawn packet rounds position to 1/32 block and angles to 1/256 turn; send the exact values. */
    @Override
    public void writeSpawnData(ByteBuf buf) {
        buf.writeDouble(posX);
        buf.writeDouble(posY);
        buf.writeDouble(posZ);
        buf.writeFloat(rotationYaw);
        buf.writeInt(seatBlock.getX());
        buf.writeInt(seatBlock.getY());
        buf.writeInt(seatBlock.getZ());
    }

    @Override
    public void readSpawnData(ByteBuf buf) {
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        float yaw = buf.readFloat();
        seatBlock = new BlockPos(buf.readInt(), buf.readInt(), buf.readInt());
        setLocationAndAngles(x, y, z, yaw, 0.0F);
        prevRotationYaw = yaw;
    }
}
