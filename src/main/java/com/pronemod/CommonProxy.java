package com.pronemod;

import com.pronemod.network.MessageHello;
import com.pronemod.network.MessageSyncPose;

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

    /** Client: smoke, sparks, crackling and sizzling for a campfire, once a tick. */
    public void campfireTick(TileEntityCampfire campfire) {
    }
}
