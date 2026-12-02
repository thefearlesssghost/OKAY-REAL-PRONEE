package com.pronemod.client;

import com.pronemod.Pose;
import com.pronemod.PoseLogic;
import com.pronemod.PoseState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MovementInput;

/**
 * Wraps the normal keyboard movement input. Prone: crawl at sneaking speed (which also stops sprinting),
 * no jumping. Sitting or lying: you stay put (jump or sneak gets you up instead, see ClientEvents).
 */
public class PoseMovementInput extends MovementInput {
    private final MovementInput wrapped;
    private final EntityPlayer player;

    public PoseMovementInput(MovementInput wrapped, EntityPlayer player) {
        this.wrapped = wrapped;
        this.player = player;
    }

    @Override
    public void updatePlayerMoveState() {
        wrapped.updatePlayerMoveState();
        moveStrafe = wrapped.moveStrafe;
        moveForward = wrapped.moveForward;
        jump = wrapped.jump;
        sneak = wrapped.sneak;

        Pose pose = PoseState.poseOf(player);
        if (pose == Pose.PRONE) {
            moveStrafe *= PoseLogic.CRAWL_SPEED;
            moveForward *= PoseLogic.CRAWL_SPEED;
            jump = false;
        } else if (pose.isStationary()) {
            moveStrafe = 0.0F;
            moveForward = 0.0F;
            jump = false;
            sneak = false;
        }
    }
}
