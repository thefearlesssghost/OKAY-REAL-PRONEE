package com.pronemod;

import java.util.Locale;

/**
 * Everything a player can be doing. Heights are the hitbox for each pose and were measured
 * from the posed model (including armor), so the model never pokes through a ceiling.
 */
public enum Pose {
    STANDING(1.8F, 1.62F),
    PRONE(0.82F, 0.45F),
    SITTING(1.45F, 1.0F),
    LYING(0.9F, 0.7F),
    WAVING(1.8F, 1.62F),
    /** Sitting on a stair or slab. Never asked for directly: it's what riding a seat looks like. */
    SEATED(1.8F, 1.62F);

    public final float height;
    public final float eyeHeight;

    Pose(float height, float eyeHeight) {
        this.height = height;
        this.eyeHeight = eyeHeight;
    }

    /** Poses that change your hitbox and tip the model over. */
    public boolean isLowered() {
        return this == PRONE || this == SITTING || this == LYING;
    }

    /** Poses where you stay put until you get up. */
    public boolean isStationary() {
        return this == SITTING || this == LYING;
    }

    public String translationKey() {
        return "pose.pronemod." + name().toLowerCase(Locale.ROOT);
    }

    public static Pose byId(int id) {
        Pose[] all = values();
        return id >= 0 && id < all.length ? all[id] : STANDING;
    }
}
