package com.pronemod;

import com.pronemod.network.MessageHello;
import com.pronemod.network.MessageSyncPose;
import net.minecraft.entity.player.EntityPlayer;

/** Server-side proxy. The client overrides these in ClientProxy. */
public class CommonProxy {
    public void preInit() {
    }

    public void init() {
    }

    public void handleSync(MessageSyncPose message) {
    }

    public void handleHello(MessageHello message) {
    }

    /**
     * Client: a marshmallow has been over the fire this many ticks (shows the roasting meter). If you've
     * walked away from the fire, pull it out.
     */
    public void roasting(EntityPlayer player, int ticks, boolean awayFromFire) {
    }

    /** Client: smoke, sparks, crackling and sizzling for a campfire, once a tick. */
    public void campfireTick(TileEntityCampfire campfire) {
    }
}
