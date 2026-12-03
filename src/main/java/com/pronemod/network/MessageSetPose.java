package com.pronemod.network;

import com.pronemod.Pose;
import com.pronemod.PoseState;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** Client to server: the pose I'd like, and which way my body should face if I'm sitting or lying. */
public class MessageSetPose implements IMessage {
    public Pose pose = Pose.STANDING;
    public float bodyYaw;

    public MessageSetPose() {
    }

    public MessageSetPose(Pose pose, float bodyYaw) {
        this.pose = pose;
        this.bodyYaw = bodyYaw;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pose = Pose.byId(buf.readByte());
        bodyYaw = buf.readFloat();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(pose.ordinal());
        buf.writeFloat(bodyYaw);
    }

    public static class Handler implements IMessageHandler<MessageSetPose, IMessage> {
        @Override
        public IMessage onMessage(final MessageSetPose message, MessageContext ctx) {
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            // Packets arrive on the network thread; hop onto the server thread before touching the player
            player.getServerForPlayer().addScheduledTask(() -> {
                PoseState state = PoseState.get(player);
                if (state != null) {
                    state.requested = message.pose;
                    if (!Float.isNaN(message.bodyYaw) && !Float.isInfinite(message.bodyYaw)) {
                        state.bodyYaw = message.bodyYaw;
                    }
                }
            });
            return null;
        }
    }
}
