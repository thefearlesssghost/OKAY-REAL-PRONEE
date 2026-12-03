package com.pronemod.network;

import com.pronemod.VillagerChat;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** Client to server: I greeted (or antagonized) this villager. */
public class MessageTalk implements IMessage {
    public int entityId;
    public boolean antagonize;

    public MessageTalk() {
    }

    public MessageTalk(int entityId, boolean antagonize) {
        this.entityId = entityId;
        this.antagonize = antagonize;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        entityId = buf.readInt();
        antagonize = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeBoolean(antagonize);
    }

    public static class Handler implements IMessageHandler<MessageTalk, IMessage> {
        @Override
        public IMessage onMessage(final MessageTalk message, MessageContext ctx) {
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            player.getServerForPlayer().addScheduledTask(() -> {
                Entity target = player.worldObj.getEntityByID(message.entityId);
                if (target instanceof EntityVillager) {
                    VillagerChat.talk(player, (EntityVillager) target, message.antagonize);
                }
            });
            return null;
        }
    }
}
