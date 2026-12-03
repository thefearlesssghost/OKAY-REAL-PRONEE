package com.pronemod.client;

import com.pronemod.EntitySeat;
import com.pronemod.Pose;
import com.pronemod.PoseLogic;
import com.pronemod.PoseState;
import com.pronemod.ProneMod;
import com.pronemod.SeatLogic;
import com.pronemod.VillagerChat;
import com.pronemod.network.MessageHello;
import com.pronemod.network.MessageSetPose;
import com.pronemod.network.MessageSit;
import com.pronemod.network.MessageTalk;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.HashMap;
import java.util.Map;

public class ClientEvents {
    private static final String CATEGORY = "key.categories.pronemod";

    public static KeyBinding wheelKey;
    public static KeyBinding proneKey;
    public static KeyBinding sitKey;
    public static KeyBinding lieKey;
    public static KeyBinding waveKey;
    public static KeyBinding greetKey;
    public static KeyBinding antagonizeKey;

    /** Set once the server says it has the mod. Poses stay off until then. */
    public static boolean serverHasMod = false;
    /** The server's seat settings (sent with its hello). */
    public static boolean serverSeats = false;
    public static boolean serverSeatsNeedEmptyHand = false;

    /** Set when a right-click sat you down, so the same click doesn't go on to use your held item. */
    private static boolean swallowItemUse;

    /** Pose updates for players that hadn't appeared on our side yet. */
    private static final Map<Integer, Pending> pendingSync = new HashMap<Integer, Pending>();

    private EntityPlayerSP lastPlayer;
    private Pose lastSentPose;
    private float lastSentYaw;
    private boolean jumpWasDown;
    private boolean sneakWasDown;
    private static boolean warnedNoServerMod;

    private static class Pending {
        final Pose pose;
        final float yaw;

        Pending(Pose pose, float yaw) {
            this.pose = pose;
            this.yaw = yaw;
        }
    }

    public static void registerKeys() {
        wheelKey = new KeyBinding("key.pronemod.wheel", Keyboard.KEY_Z, CATEGORY);
        // Direct shortcuts, unbound by default
        proneKey = new KeyBinding("key.pronemod.prone", Keyboard.KEY_NONE, CATEGORY);
        sitKey = new KeyBinding("key.pronemod.sit", Keyboard.KEY_NONE, CATEGORY);
        lieKey = new KeyBinding("key.pronemod.lie", Keyboard.KEY_NONE, CATEGORY);
        waveKey = new KeyBinding("key.pronemod.wave", Keyboard.KEY_NONE, CATEGORY);
        ClientRegistry.registerKeyBinding(wheelKey);
        ClientRegistry.registerKeyBinding(proneKey);
        ClientRegistry.registerKeyBinding(sitKey);
        ClientRegistry.registerKeyBinding(lieKey);
        ClientRegistry.registerKeyBinding(waveKey);
        // Greet and Antagonize: look at a villager and press one
        greetKey = new KeyBinding("key.pronemod.greet", Keyboard.KEY_G, CATEGORY);
        antagonizeKey = new KeyBinding("key.pronemod.antagonize", Keyboard.KEY_H, CATEGORY);
        ClientRegistry.registerKeyBinding(greetKey);
        ClientRegistry.registerKeyBinding(antagonizeKey);
    }

    /** Whether the wheel key is physically held (works for mouse buttons too). */
    static boolean isWheelKeyDown() {
        int code = wheelKey.getKeyCode();
        if (code < 0) {
            return Mouse.isButtonDown(code + 100);
        }
        return code > 0 && Keyboard.isKeyDown(code);
    }

    /** Reads keys and tells the server what you want. */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) {
            // Back at the menu: forget everything about the last server
            serverHasMod = false;
            serverSeats = false;
            warnedNoServerMod = false;
            lastPlayer = null;
            pendingSync.clear();
            return;
        }
        PoseState state = PoseState.get(player);
        if (state == null) {
            return;
        }

        // A new player object means we joined, respawned or changed dimension; resync with the server
        if (player != lastPlayer) {
            lastPlayer = player;
            lastSentPose = null;
        }

        if (mc.currentScreen == null) {
            while (wheelKey.isPressed()) {
                if (checkServer()) {
                    mc.displayGuiScreen(new PoseWheelScreen());
                }
            }
            while (proneKey.isPressed()) {
                choose(Pose.PRONE);
            }
            while (sitKey.isPressed()) {
                choose(Pose.SITTING);
            }
            while (lieKey.isPressed()) {
                choose(Pose.LYING);
            }
            while (waveKey.isPressed()) {
                choose(Pose.WAVING);
            }
            while (greetKey.isPressed()) {
                talk(false);
            }
            while (antagonizeKey.isPressed()) {
                talk(true);
            }

            // Jump gets you up from any pose or seat; sneak also gets you up from sitting or lying
            // (sneaking off a seat is vanilla's own dismount)
            boolean jumpDown = mc.gameSettings.keyBindJump.isKeyDown();
            boolean sneakDown = mc.gameSettings.keyBindSneak.isKeyDown();
            if (jumpDown && !jumpWasDown && state.pose.isLowered()) {
                state.requested = Pose.STANDING;
            }
            if (jumpDown && !jumpWasDown && player.ridingEntity instanceof EntitySeat) {
                ProneMod.network.sendToServer(MessageSit.standUp());
            }
            if (sneakDown && !sneakWasDown && state.pose.isStationary()) {
                state.requested = Pose.STANDING;
            }
            jumpWasDown = jumpDown;
            sneakWasDown = sneakDown;
        }

        swallowItemUse = false;
        PoseLogic.tickRequest(player, state, true);
        if (!serverHasMod) {
            state.requested = Pose.STANDING;
        }

        boolean yawMatters = state.requested.isStationary();
        if (serverHasMod && (state.requested != lastSentPose || (yawMatters && state.bodyYaw != lastSentYaw))) {
            ProneMod.network.sendToServer(new MessageSetPose(state.requested, state.bodyYaw));
            lastSentPose = state.requested;
            lastSentYaw = state.bodyYaw;
        }
    }

    /**
     * Picks a pose from the wheel or a shortcut key. Picking the pose you're already in gets you up.
     * Null (the wheel's middle) means "stand up".
     */
    public static void choose(Pose pose) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || !checkServer()) {
            return;
        }
        PoseState state = PoseState.get(player);
        if (state == null) {
            return;
        }
        if (player.ridingEntity instanceof EntitySeat && (pose == null || pose == Pose.STANDING)) {
            ProneMod.network.sendToServer(MessageSit.standUp());
            return;
        }
        if (pose == null || pose == Pose.STANDING || pose == state.pose) {
            state.requested = Pose.STANDING;
            return;
        }
        if (!PoseLogic.canUse(player, pose)) {
            status("pose.pronemod.cant");
            return;
        }
        // Going lower always fits; getting taller (prone -> sit, say) needs headroom
        if (pose.height > state.pose.height && !PoseLogic.fits(player, pose.height)) {
            status("pose.pronemod.noroom");
            return;
        }
        if (pose.isStationary()) {
            Float yaw = PoseSpace.findBodyYaw(player, pose);
            if (yaw == null) {
                status("pose.pronemod.noroom");
                return;
            }
            state.bodyYaw = yaw;
        }
        state.requested = pose;
    }

    /**
     * Right-clicking stairs or a slab sits you on it; sneak + right-click does whatever it normally would
     * (place a block against it, say). Decided here on the client so the click never reaches the block.
     */
    @SubscribeEvent
    public void onInteract(PlayerInteractEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = event.entityPlayer;
        if (player != mc.thePlayer || !player.worldObj.isRemote) {
            return;
        }
        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_AIR) {
            // The same click carries on to "use the item in your hand" (eat, throw a pearl...): not this time
            if (swallowItemUse) {
                swallowItemUse = false;
                event.setCanceled(true);
            }
            return;
        }
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || !serverHasMod
                || player.isSneaking() || player.isRiding() || player.isPlayerSleeping() || player.isSpectator()) {
            return;
        }
        // Log benches are always seats; stairs and slabs follow the server's settings
        if (!SeatLogic.isBench(player.worldObj, event.pos)
                && (!serverSeats || (serverSeatsNeedEmptyHand && player.getHeldItem() != null))) {
            return;
        }
        SeatLogic.Seat seat = SeatLogic.find(player.worldObj, event.pos, player);
        if (seat == null) {
            return;
        }
        event.setCanceled(true);
        swallowItemUse = true;
        if (SeatLogic.occupied(player.worldObj, event.pos)) {
            status("seat.pronemod.taken");
        } else if (!SeatLogic.hasRoom(player.worldObj, seat, player)) {
            status("seat.pronemod.noroom");
        } else {
            ProneMod.network.sendToServer(MessageSit.sit(event.pos));
        }
    }

    /** Greet or antagonize the villager you're looking at. */
    private static void talk(boolean antagonize) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!checkServer()) {
            return;
        }
        EntityVillager villager = lookedAtVillager(mc.thePlayer);
        if (villager == null) {
            status("talk.pronemod.nobody");
            return;
        }
        mc.thePlayer.swingItem();
        ProneMod.network.sendToServer(new MessageTalk(villager.getEntityId(), antagonize));
    }

    /** The nearest villager your crosshair is on, within talking range, with nothing solid in between. */
    private static EntityVillager lookedAtVillager(EntityPlayerSP player) {
        double range = VillagerChat.TALK_RANGE;
        Vec3 eye = player.getPositionEyes(1.0F);
        Vec3 look = player.getLook(1.0F);
        Vec3 end = eye.addVector(look.xCoord * range, look.yCoord * range, look.zCoord * range);
        AxisAlignedBB sweep = player.getEntityBoundingBox()
                .addCoord(look.xCoord * range, look.yCoord * range, look.zCoord * range).expand(1.0D, 1.0D, 1.0D);
        EntityVillager best = null;
        double bestDist = range + 1.0D;
        for (Entity e : player.worldObj.getEntitiesWithinAABBExcludingEntity(player, sweep)) {
            if (!(e instanceof EntityVillager) || !e.isEntityAlive()) {
                continue;
            }
            // A little bigger than the villager, so you don't have to aim at its exact pixels
            AxisAlignedBB box = e.getEntityBoundingBox().expand(0.3D, 0.3D, 0.3D);
            MovingObjectPosition hit = box.calculateIntercept(eye, end);
            Vec3 at = box.isVecInside(eye) ? eye : hit == null ? null : hit.hitVec;
            if (at == null) {
                continue;
            }
            double dist = eye.distanceTo(at);
            if (dist >= bestDist) {
                continue;
            }
            MovingObjectPosition wall = player.worldObj.rayTraceBlocks(eye, at, false, true, false);
            if (wall == null || wall.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
                best = (EntityVillager) e;
                bestDist = dist;
            }
        }
        return best;
    }

    private static boolean checkServer() {
        if (serverHasMod) {
            return true;
        }
        if (!warnedNoServerMod) {
            warnedNoServerMod = true;
            status("pose.pronemod.noserver");
        }
        return false;
    }

    /** A short message above the hotbar, the same spot vanilla uses for "Now playing". */
    private static void status(String key) {
        Minecraft.getMinecraft().ingameGUI.setRecordPlaying(I18n.format(key), false);
    }

    /** Applies hitbox and eye height at the start of every player tick, before movement runs. */
    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (!event.player.worldObj.isRemote) {
            return;
        }
        EntityPlayer player = event.player;
        PoseState state = PoseState.get(player);
        if (state == null) {
            return;
        }

        if (event.phase == TickEvent.Phase.START) {
            if (player == Minecraft.getMinecraft().thePlayer) {
                EntityPlayerSP self = (EntityPlayerSP) player;
                if (!(self.movementInput instanceof PoseMovementInput)) {
                    self.movementInput = new PoseMovementInput(self.movementInput, self);
                }
                PoseLogic.apply(self, state, PoseLogic.target(self, state));
            } else {
                Pending pending = pendingSync.remove(player.getEntityId());
                if (pending != null) {
                    state.remotePose = pending.pose;
                    state.bodyYaw = pending.yaw;
                }
                Pose pose = player.isPlayerSleeping() ? Pose.STANDING : state.remotePose;
                PoseLogic.apply(player, state, pose);
            }
            return;
        }

        // END of the tick, after vanilla has turned the body: lock or settle where the body faces
        if (player.ridingEntity instanceof EntitySeat) {
            player.renderYawOffset = player.ridingEntity.rotationYaw;
            player.prevRenderYawOffset = player.ridingEntity.rotationYaw;
        } else if (state.pose.isStationary()) {
            player.renderYawOffset = state.bodyYaw;
            player.prevRenderYawOffset = state.bodyYaw;
        } else if (state.pose == Pose.PRONE) {
            double dx = player.posX - player.prevPosX;
            double dz = player.posZ - player.prevPosZ;
            if (dx * dx + dz * dz < 1.0E-4D) {
                // Lying still: the body doesn't spin to follow your view, only your head turns
                player.renderYawOffset = player.prevRenderYawOffset;
            }
        }
        state.prevSlide = state.slide;
        if (state.pose == Pose.PRONE) {
            // Wall probes: skip them for prone players too far away to see the detail
            Entity viewer = Minecraft.getMinecraft().getRenderViewEntity();
            if (viewer == null || viewer == player || viewer.getDistanceSqToEntity(player) < 48.0D * 48.0D) {
                state.slide += (PoseSpace.proneSlide(player) - state.slide) * 0.5F;
                // How wide each arm can sweep without reaching a wall (only matters while crawling);
                // opening up eases in, closing in is immediate
                double mx = player.posX - player.prevPosX;
                double mz = player.posZ - player.prevPosZ;
                if (mx * mx + mz * mz >= 1.0E-4D) {
                    float right = PoseSpace.crawlSweep(player, state.slide, 1);
                    float left = PoseSpace.crawlSweep(player, state.slide, -1);
                    state.sweepRight = right < state.sweepRight ? right : state.sweepRight + (right - state.sweepRight) * 0.3F;
                    state.sweepLeft = left < state.sweepLeft ? left : state.sweepLeft + (left - state.sweepLeft) * 0.3F;
                }
            }
        } else {
            state.slide = 0.0F;
            state.prevSlide = 0.0F;
        }
    }

    static void onSync(int entityId, Pose pose, float yaw, boolean force) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null) {
            return;
        }
        Entity entity = mc.theWorld.getEntityByID(entityId);
        if (entity == mc.thePlayer) {
            // Your own pose is decided locally; the server only ever forces you prone (login in a crawl space)
            PoseState state = PoseState.get(mc.thePlayer);
            if (force && pose == Pose.PRONE && state != null) {
                PoseLogic.apply(mc.thePlayer, state, Pose.PRONE);
            }
        } else if (entity instanceof EntityPlayer) {
            PoseState state = PoseState.get((EntityPlayer) entity);
            if (state != null) {
                state.remotePose = pose;
                state.bodyYaw = yaw;
            }
        } else {
            pendingSync.put(entityId, new Pending(pose, yaw));
        }
    }

    static void onHello(MessageHello message) {
        serverHasMod = true;
        serverSeats = message.seats;
        serverSeatsNeedEmptyHand = message.seatsNeedEmptyHand;
    }
}
