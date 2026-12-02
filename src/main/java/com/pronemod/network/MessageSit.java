package com.pronemod.network;

import com.pronemod.SeatLogic;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** Client to server: sit on the stairs/slab at this block, or (with no block) get up off my seat. */
public class MessageSit implements IMessage {
    public boolean standUp;
    public int x;
    public int y;
    public int z;

    public MessageSit() {
    }

    public static MessageSit sit(BlockPos pos) {
        MessageSit m = new MessageSit();
        m.x = pos.getX();
        m.y = pos.getY();
        m.z = pos.getZ();
        return m;
    }

    public static MessageSit standUp() {
        MessageSit m = new MessageSit();
        m.standUp = true;
        return m;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        standUp = buf.readBoolean();
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(standUp);
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
    }

    public static class Handler implements IMessageHandler<MessageSit, IMessage> {
        @Override
        public IMessage onMessage(final MessageSit message, MessageContext ctx) {
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            player.getServerForPlayer().addScheduledTask(() -> {
                if (message.standUp) {
                    SeatLogic.standUp(player);
                } else {
                    SeatLogic.sit(player, new BlockPos(message.x, message.y, message.z));
                }
            });
            return null;
        }
    }
}
