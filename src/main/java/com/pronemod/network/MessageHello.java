package com.pronemod.network;

import com.pronemod.ProneConfig;
import com.pronemod.ProneMod;
import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/**
 * Server to client on login: "this server has the Prone mod", plus the server's seat settings.
 * Without it the client won't let you go prone, so you can't end up with a hitbox the server rejects.
 */
public class MessageHello implements IMessage {
    public boolean seats;
    public boolean seatsNeedEmptyHand;

    public MessageHello() {
    }

    public static MessageHello fromConfig() {
        MessageHello m = new MessageHello();
        m.seats = ProneConfig.seats;
        m.seatsNeedEmptyHand = ProneConfig.seatsNeedEmptyHand;
        return m;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        seats = buf.readBoolean();
        seatsNeedEmptyHand = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(seats);
        buf.writeBoolean(seatsNeedEmptyHand);
    }

    public static class Handler implements IMessageHandler<MessageHello, IMessage> {
        @Override
        public IMessage onMessage(MessageHello message, MessageContext ctx) {
            ProneMod.proxy.handleHello(message);
            return null;
        }
    }
}
