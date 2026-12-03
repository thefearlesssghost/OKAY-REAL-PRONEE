package com.pronemod;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.common.IExtendedEntityProperties;

/** Per-player pose data, attached to every player entity on both sides. Not saved to disk. */
public class PoseState implements IExtendedEntityProperties {
    public static final String KEY = "pronemod";

    /** What the player asked for. */
    public Pose requested = Pose.STANDING;

    /** What the player is actually doing right now (hitbox, eye height and model all follow this). */
    public Pose pose = Pose.STANDING;

    /** Which way the body faces while sitting or lying (chosen so it fits the space around you). */
    public float bodyYaw;

    /** Ticks spent in the current pose. */
    public int poseTicks;

    /** Client side, other players only: the pose the server last told us about. */
    public Pose remotePose = Pose.STANDING;

    /** Client side: how far a prone body slides back from a wall in front of it, so the head doesn't go in. */
    public float slide;
    public float prevSlide;

    /** Client side: how far each arm may sweep out while crawling before it would reach a wall (radians). */
    public float sweepRight = 9.0F;
    public float sweepLeft = 9.0F;

    /** Server side: blocks crawled this session, for the "Army Crawl" achievement. */
    public double crawled;

    /** World time until which you can't start roasting another marshmallow (one just caught fire). */
    public long roastBlockedUntil;

    /** Server side: when you last greeted or antagonized a villager, and what you said lately (to vary it). */
    public long lastTalk = Long.MIN_VALUE / 2;
    public final java.util.ArrayDeque<Integer> recentLines = new java.util.ArrayDeque<Integer>();

    public void rememberLine(int id) {
        recentLines.addLast(id);
        while (recentLines.size() > 6) {
            recentLines.removeFirst();
        }
    }

    public static PoseState get(EntityPlayer player) {
        return (PoseState) player.getExtendedProperties(KEY);
    }

    public static Pose poseOf(Entity entity) {
        if (!(entity instanceof EntityPlayer)) {
            return Pose.STANDING;
        }
        PoseState state = get((EntityPlayer) entity);
        return state == null ? Pose.STANDING : state.pose;
    }

    @Override
    public void saveNBTData(NBTTagCompound compound) {
    }

    @Override
    public void loadNBTData(NBTTagCompound compound) {
    }

    @Override
    public void init(Entity entity, World world) {
    }
}
