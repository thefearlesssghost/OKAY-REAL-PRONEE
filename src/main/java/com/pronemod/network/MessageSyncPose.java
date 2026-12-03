package com.pronemod.network;

import com.pronemod.Pose;
import com.pronemod.ProneMod;
import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/**
 * Server to client: player X is now in pose Y.
 * {@code force} is only used to put your own player down on login when there's no room to stand.
 */
public class MessageSyncPose implements IMessage {
    public int entityId;
    public Pose pose = Pose.STANDING;
    public float bodyYaw;
    public boolean force;

    public MessageSyncPose() {
    }

    public MessageSyncPose(int entityId, Pose pose, float bodyYaw, boolean force) {
        this.entityId = entityId;
        this.pose = pose;
        this.bodyYaw = bodyYaw;
        this.force = force;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        entityId = buf.readInt();
        pose = Pose.byId(buf.readByte());
        bodyYaw = buf.readFloat();
        force = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeByte(pose.ordinal());
        buf.writeFloat(bodyYaw);
        buf.writeBoolean(force);
    }

    public static class Handler implements IMessageHandler<MessageSyncPose, IMessage> {
        @Override
        public IMessage onMessage(MessageSyncPose message, MessageContext ctx) {
            ProneMod.proxy.handleSync(message);
            return null;
        }
    }
}
