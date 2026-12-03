package com.pronemod.client;

import com.pronemod.EntitySeat;
import com.pronemod.Pose;
import com.pronemod.PoseState;
import com.pronemod.ProneConfig;
import com.pronemod.SeatLogic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * Draws players in their pose.
 *
 * The whole body is moved/tipped in {@link #onRenderPlayerPre} and the limbs are set in {@link #poseModel}
 * (called from MixinModelBiped). Every number here comes from a geometry check of the 1.8.9 player model
 * (classic and slim arms, with the outer skin layer and with armor): no part goes into the ground, and no
 * limb goes into another one.
 */
public class PoseRenderer {
    private static final float DEG = (float) Math.PI / 180.0F;
    /** One model pixel in blocks (the player model is drawn at 15/16 scale). */
    private static final float PX = 0.9375F / 16.0F;

    // Prone: on your front, head up looking forward, arms flat beside the head
    static final float PRONE_SHIFT = 0.9542F;
    static final float PRONE_LIFT_PX = 2.0F;
    static final float PRONE_HEAD_Z = 2.0F;
    static final float PRONE_HEAD_YAW = 50.0F;
    static final float PRONE_ARM_IN = 0.04F;
    static final float PRONE_ARM_PULL = 0.3F;
    static final float PRONE_LEG_SPREAD = 0.03F;

    // Crawling (modelled on modern Minecraft's crawl): both arms reach ahead, sweep out and back along the
    // ground, lift, swing forward wide of the head and slide back in; the legs flutter-kick upward
    static final float CRAWL_PERIOD = 26.0F;      // limbSwing per stroke: the same pace as modern crawling
    static final float CRAWL_SWEEP = 1.85F;       // how far the arms sweep out from overhead, given room
    static final float CRAWL_CLEAR = 1.1F;        // carried forward this wide, clear of the head
    static final float CRAWL_CLEAR_LO = 0.6F;     // with less room than this, the arms stay on the ground
    static final float CRAWL_LIFT = 0.4F;
    static final float CRAWL_SHRUG = 1.0F;        // shoulder moves out this many pixels with the arm up
    static final float CRAWL_KICK = 0.4F;
    static final float[] CRAWL_KEYS = {0.5F, 0.6F, 0.8F, 0.88F}; // pull | lift | swing | lower | slide
    /** How far to the side (blocks from the body's middle, with armor) the arms reach at each sweep angle. */
    private static final float[] SWEEP_ANGLE = {0.0F, 0.2F, 0.4F, 0.6F, 0.8F, 1.0F, 1.2F};
    private static final float[] SWEEP_REACH = {0.534F, 0.627F, 0.739F, 0.834F, 0.907F, 0.955F, 0.977F};

    // Seated on stairs or a slab: thighs along the seat, hands resting on your lap. The arms stay inside the
    // width of the body below the shoulders, so armrests beside the seat (signs, trapdoors, blocks) stay clear.
    static final float SEAT_ARM_FWD = 1.2F;
    static final float SEAT_ARM_IN = 0.3F;
    static final float SEAT_LEG_SPLAY = 0.1F;
    static final float SEAT_HEAD_YAW = 40.0F;
    static final float SEAT_PITCH_MAX = 60.0F;

    // Lying back: on your back, hands behind your head propping it up
    static final float LIE_SHIFT = 0.9546F;
    static final float LIE_LIFT_PX = 2.0F;
    static final float LIE_HEAD_Z = -6.5F;
    static final float LIE_HEAD_YAW = 8.0F;
    static final float LIE_ARM_IN = 0.41F;
    static final float LIE_LEG_SPREAD = 0.06F;

    // Sitting: on the ground, legs out, leaning back on your hands
    static final float SIT_LEAN = 35.0F;
    static final float SIT_HEAD_COMP = 0.6F;
    static final float SIT_ARM_BACK = 20.0F;
    static final float SIT_ARM_OUT = 0.12F;
    static final float SIT_ARM_PX_OUT = 0.5F;
    static final float SIT_LEG_SPLAY = 0.12F;
    static final float SIT_HIP_PX = 2.45F;
    static final float SIT_SHIFT = -0.1482F;
    static final float SIT_HIP0 = (1.5078125F - 0.75F) * 0.9375F;
    static final float SIT_PITCH_MIN = -40.0F;
    static final float SIT_PITCH_MAX = 24.0F;
    static final float SIT_HEAD_YAW = 35.0F;

    // Waving: right arm up, hand rocking side to side
    static final float WAVE_ARM_X = -2.9F;
    static final float WAVE_ARM_OUT = 0.25F;
    static final float WAVE_AMOUNT = 0.5F;
    static final float WAVE_HEAD = 25.0F;

    /** Set by the pose wheel to draw a preview of a pose on your own player. */
    static Pose previewPose;

    /** The player being drawn right now and the pose they're in (rendering is single-threaded). */
    private static EntityPlayer current;
    private static Pose currentPose = Pose.STANDING;
    private static boolean pushed;
    private static boolean currentWaving;
    private static boolean currentArmor;
    private static float currentSweepRight = CRAWL_SWEEP;
    private static float currentSweepLeft = CRAWL_SWEEP;

    /** The pose the model should take, or null if this entity isn't being drawn in a pose right now. */
    public static Pose posing(Entity entity) {
        return entity != null && entity == current ? currentPose : null;
    }

    /** Held items, stuck arrows and capes would end up in the ground or your head in these poses. */
    public static boolean hideExtras(Entity entity) {
        Pose pose = posing(entity);
        return pose != null && pose.isLowered();
    }

    /** Capes hang into the ground or the seat in these poses. */
    public static boolean hideCape(Entity entity) {
        Pose pose = posing(entity);
        return pose != null && (pose.isStationary() || pose == Pose.SEATED);
    }

    /** The widest sweep (radians) that keeps the arms out of a wall this far (blocks) from the body's middle. */
    public static float sweepForRoom(float room) {
        if (room >= SWEEP_REACH[SWEEP_REACH.length - 1]) {
            return CRAWL_SWEEP;
        }
        if (room <= SWEEP_REACH[0]) {
            return 0.0F;
        }
        for (int i = 1; i < SWEEP_REACH.length; i++) {
            if (room < SWEEP_REACH[i]) {
                float t = (room - SWEEP_REACH[i - 1]) / (SWEEP_REACH[i] - SWEEP_REACH[i - 1]);
                return SWEEP_ANGLE[i - 1] + t * (SWEEP_ANGLE[i] - SWEEP_ANGLE[i - 1]);
            }
        }
        return CRAWL_SWEEP;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        EntityPlayer player = event.entityPlayer;
        boolean preview = previewPose != null && player == Minecraft.getMinecraft().thePlayer;
        PoseState state = PoseState.get(player);
        Pose pose;
        if (preview) {
            pose = previewPose;
        } else {
            // The inventory screen draws your player at 0,0,0 with shadows switched off; keep that one standing.
            // (Your own body in third person is also drawn at 0,0,0, but with shadows on.)
            if (state == null || (event.x == 0.0D && event.y == 0.0D && event.z == 0.0D
                    && !Minecraft.getMinecraft().getRenderManager().isRenderShadow())) {
                return;
            }
            pose = state.pose;
        }
        boolean waving = pose == Pose.WAVING;
        if (!preview && player.ridingEntity instanceof EntitySeat) {
            pose = Pose.SEATED;
        }
        if (pose == Pose.STANDING) {
            return;
        }

        current = player;
        currentPose = pose;
        currentWaving = waving;
        currentArmor = wearsArmor(player);
        currentSweepRight = state == null || preview ? CRAWL_SWEEP : state.sweepRight;
        currentSweepLeft = state == null || preview ? CRAWL_SWEEP : state.sweepLeft;
        pushed = pose.isLowered() || pose == Pose.SEATED;
        if (!pushed) {
            return; // waving only moves the arm
        }

        // Vanilla moves sneaking players (other than yourself) down a little before drawing them
        double modelY = event.y;
        if (player.isSneaking() && !(player instanceof EntityPlayerSP)) {
            modelY -= 0.125D;
        }
        float bodyYaw = interpolateRotation(player.prevRenderYawOffset, player.renderYawOffset, event.partialRenderTick);
        float corpseYaw = 180.0F - bodyYaw;
        // Sit the body on the ground: just above the skin's outer layer, or above armor if any is worn
        float pad = currentArmor ? 1.0F : 0.25F;
        float x = (float) event.x;
        float y = (float) event.y;
        float z = (float) event.z;

        // Work in the body's own frame (feet at the origin, facing -Z), then hand back to vanilla
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, z);
        GlStateManager.rotate(corpseYaw, 0.0F, 1.0F, 0.0F);
        switch (pose) {
            case PRONE: {
                float slide = (preview || state == null) ? 0.0F
                        : state.prevSlide + (state.slide - state.prevSlide) * event.partialRenderTick;
                GlStateManager.rotate(-90.0F, 1.0F, 0.0F, 0.0F);
                GlStateManager.translate(0.0F, -(PRONE_SHIFT + slide), (PRONE_LIFT_PX + pad) * PX);
                break;
            }
            case LYING:
                GlStateManager.rotate(90.0F, 1.0F, 0.0F, 0.0F);
                GlStateManager.translate(0.0F, -LIE_SHIFT, -(LIE_LIFT_PX + pad) * PX);
                break;
            case SITTING:
                GlStateManager.translate(0.0F, (SIT_HIP_PX + pad) * PX, SIT_SHIFT);
                GlStateManager.rotate(SIT_LEAN, 1.0F, 0.0F, 0.0F);
                GlStateManager.translate(0.0F, -SIT_HIP0, 0.0F);
                break;
            case SEATED:
                // Down onto the seat (the hitbox sits a little higher, flush with the seat block), then up by the
                // outer layer / armor so that's what rests on it
                GlStateManager.translate(0.0F, pad * PX - SeatLogic.RENDER_DROP, 0.0F);
                break;
            default:
                break;
        }
        GlStateManager.rotate(-corpseYaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.translate(-x, (float) -modelY, -z);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        if (current != null && event.entityPlayer == current) {
            if (pushed) {
                GlStateManager.popMatrix();
            }
            current = null;
            currentPose = Pose.STANDING;
            currentWaving = false;
            pushed = false;
        }
    }

    /** Name tags are drawn inside the player render; put them back upright above the posed body. */
    @SuppressWarnings("rawtypes")
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onRenderNameTag(RenderLivingEvent.Specials.Pre event) {
        if (pushed && current != null && event.entity == current) {
            GlStateManager.popMatrix();
            GlStateManager.pushMatrix();
        }
    }

    /** Called from MixinModelBiped right after vanilla has posed the model (and any armor on it). */
    public static void poseModel(ModelBiped m, Pose pose, float limbSwing, float limbSwingAmount,
                                 float ageInTicks, float netHeadYaw, float headPitch) {
        if (pose.isLowered()) {
            // No crouch, no attack twist while lying/sitting
            m.bipedBody.rotateAngleX = 0.0F;
            m.bipedBody.rotateAngleY = 0.0F;
            m.bipedRightLeg.rotationPointY = 12.0F;
            m.bipedLeftLeg.rotationPointY = 12.0F;
            m.bipedRightLeg.rotationPointZ = 0.0F;
            m.bipedLeftLeg.rotationPointZ = 0.0F;
            m.bipedHead.rotationPointY = 0.0F;
            m.bipedRightArm.rotationPointX = -5.0F;
            m.bipedLeftArm.rotationPointX = 5.0F;
            m.bipedRightArm.rotationPointZ = 0.0F;
            m.bipedLeftArm.rotationPointZ = 0.0F;
        }

        switch (pose) {
            case PRONE: {
                // The head always faces forward and turns left/right (a roll in the model's own frame)
                float yaw = MathHelper.clamp_float(netHeadYaw, -PRONE_HEAD_YAW, PRONE_HEAD_YAW);
                m.bipedHead.rotationPointZ = PRONE_HEAD_Z;
                m.bipedHead.rotateAngleX = -90.0F * DEG;
                m.bipedHead.rotateAngleY = 0.0F;
                m.bipedHead.rotateAngleZ = -yaw * DEG;

                crawl(m, limbSwing, limbSwingAmount);
                break;
            }
            case LYING: {
                // Head propped up on the hands, turning only a little so it stays on them
                m.bipedHead.rotationPointZ = LIE_HEAD_Z;
                m.bipedHead.rotateAngleX = 0.0F;
                m.bipedHead.rotateAngleY = MathHelper.clamp_float(netHeadYaw, -LIE_HEAD_YAW, LIE_HEAD_YAW) * DEG;
                m.bipedHead.rotateAngleZ = 0.0F;
                // Arms up past the head and angled in so the hands meet underneath it
                m.bipedRightArm.rotateAngleX = (float) -Math.PI;
                m.bipedLeftArm.rotateAngleX = (float) -Math.PI;
                m.bipedRightArm.rotateAngleY = 0.0F;
                m.bipedLeftArm.rotateAngleY = 0.0F;
                m.bipedRightArm.rotateAngleZ = LIE_ARM_IN;
                m.bipedLeftArm.rotateAngleZ = -LIE_ARM_IN;
                m.bipedRightLeg.rotateAngleX = 0.0F;
                m.bipedLeftLeg.rotateAngleX = 0.0F;
                m.bipedRightLeg.rotateAngleY = 0.0F;
                m.bipedLeftLeg.rotateAngleY = 0.0F;
                m.bipedRightLeg.rotateAngleZ = LIE_LEG_SPREAD;
                m.bipedLeftLeg.rotateAngleZ = -LIE_LEG_SPREAD;
                break;
            }
            case SITTING: {
                // The body leans back, so tip the head forward to keep looking roughly where you look
                float pitch = MathHelper.clamp_float(headPitch, SIT_PITCH_MIN, SIT_PITCH_MAX);
                float yaw = MathHelper.clamp_float(netHeadYaw, -SIT_HEAD_YAW, SIT_HEAD_YAW);
                m.bipedHead.rotationPointZ = 0.0F;
                m.bipedHead.rotateAngleX = (pitch + SIT_LEAN * SIT_HEAD_COMP) * DEG;
                m.bipedHead.rotateAngleY = yaw * DEG;
                m.bipedHead.rotateAngleZ = 0.0F;
                // Arms back, hands planted on the ground behind you
                m.bipedRightArm.rotationPointX = -5.0F - SIT_ARM_PX_OUT;
                m.bipedLeftArm.rotationPointX = 5.0F + SIT_ARM_PX_OUT;
                m.bipedRightArm.rotateAngleX = (SIT_LEAN + SIT_ARM_BACK) * DEG;
                m.bipedLeftArm.rotateAngleX = (SIT_LEAN + SIT_ARM_BACK) * DEG;
                m.bipedRightArm.rotateAngleY = 0.0F;
                m.bipedLeftArm.rotateAngleY = 0.0F;
                m.bipedRightArm.rotateAngleZ = SIT_ARM_OUT;
                m.bipedLeftArm.rotateAngleZ = -SIT_ARM_OUT;
                // Legs straight out along the ground, feet a little apart
                m.bipedRightLeg.rotateAngleX = (SIT_LEAN - 90.0F) * DEG;
                m.bipedLeftLeg.rotateAngleX = (SIT_LEAN - 90.0F) * DEG;
                m.bipedRightLeg.rotateAngleY = SIT_LEG_SPLAY;
                m.bipedLeftLeg.rotateAngleY = -SIT_LEG_SPLAY;
                m.bipedRightLeg.rotateAngleZ = 0.0F;
                m.bipedLeftLeg.rotateAngleZ = 0.0F;
                break;
            }
            case SEATED: {
                // Turning or looking down too far would put your chin into your arms
                m.bipedHead.rotateAngleX = Math.min(headPitch, SEAT_PITCH_MAX) * DEG;
                m.bipedHead.rotateAngleY = MathHelper.clamp_float(netHeadYaw, -SEAT_HEAD_YAW, SEAT_HEAD_YAW) * DEG;
                m.bipedHead.rotateAngleZ = 0.0F;
                // Thighs flat along the seat, feet a little apart
                m.bipedRightLeg.rotateAngleX = (float) -Math.PI / 2.0F;
                m.bipedLeftLeg.rotateAngleX = (float) -Math.PI / 2.0F;
                m.bipedRightLeg.rotateAngleY = SEAT_LEG_SPLAY;
                m.bipedLeftLeg.rotateAngleY = -SEAT_LEG_SPLAY;
                m.bipedRightLeg.rotateAngleZ = 0.0F;
                m.bipedLeftLeg.rotateAngleZ = 0.0F;
                // Hands resting on your lap. Leave the arms to vanilla while they're doing something: swinging,
                // drawing a bow, blocking.
                boolean busy = m.aimedBow || m.heldItemRight == 3;
                if (!busy && m.swingProgress <= 0.0F) {
                    m.bipedRightArm.rotateAngleX = -SEAT_ARM_FWD;
                    m.bipedRightArm.rotateAngleY = 0.0F;
                    m.bipedRightArm.rotateAngleZ = -SEAT_ARM_IN;
                }
                if (!busy) {
                    m.bipedLeftArm.rotateAngleX = -SEAT_ARM_FWD;
                    m.bipedLeftArm.rotateAngleY = 0.0F;
                    m.bipedLeftArm.rotateAngleZ = SEAT_ARM_IN;
                }
                if (currentWaving) {
                    wave(m, ageInTicks);
                }
                break;
            }
            case WAVING: {
                m.bipedHead.rotateAngleX = MathHelper.clamp_float(headPitch, -WAVE_HEAD, WAVE_HEAD) * DEG;
                m.bipedHead.rotateAngleY = MathHelper.clamp_float(netHeadYaw, -WAVE_HEAD, WAVE_HEAD) * DEG;
                wave(m, ageInTicks);
                break;
            }
            default:
                break;
        }
        ModelBase.copyModelAngles(m.bipedHead, m.bipedHeadwear);
    }

    /** Right arm up and out, rocking side to side (always outward, never toward the head). */
    private static void wave(ModelBiped m, float ageInTicks) {
        float wave = MathHelper.sin(ageInTicks * 0.6F);
        m.bipedRightArm.rotateAngleX = WAVE_ARM_X;
        m.bipedRightArm.rotateAngleY = 0.0F;
        m.bipedRightArm.rotateAngleZ = -(WAVE_ARM_OUT + (wave + 1.0F) * 0.5F * WAVE_AMOUNT);
    }

    /**
     * The crawl: one stroke per CRAWL_PERIOD of limbSwing, both arms together, the legs kicking twice a stroke.
     * Near a wall that arm sweeps less (it never reaches the wall); in a tunnel too narrow to sweep at all, each
     * arm in turn pulls in toward the chest instead. Matches pose_prone in tools/posecheck.py.
     */
    private static void crawl(ModelBiped m, float limbSwing, float limbSwingAmount) {
        float amount = ProneConfig.crawlAnimation ? MathHelper.clamp_float(limbSwingAmount * 4.0F, 0.0F, 1.0F) : 0.0F;
        float u = limbSwing / CRAWL_PERIOD;
        u -= (float) Math.floor(u);
        float pull = MathHelper.cos(u * 2.0F * (float) Math.PI) * amount;
        crawlArm(m.bipedRightArm, 1.0F, u, amount, currentSweepRight, Math.max(0.0F, pull));
        crawlArm(m.bipedLeftArm, -1.0F, u, amount, currentSweepLeft, Math.max(0.0F, -pull));

        float kick = CRAWL_KICK * amount;
        float flutter = MathHelper.sin(u * 4.0F * (float) Math.PI);
        crawlLeg(m.bipedRightLeg, 1.0F, kick * (0.5F + 0.5F * flutter));
        crawlLeg(m.bipedLeftLeg, -1.0F, kick * (0.5F - 0.5F * flutter));
    }

    /** side: +1 right arm, -1 left arm. */
    private static void crawlArm(ModelRenderer arm, float side, float u, float amount, float room, float pull) {
        float sweep = Math.min(CRAWL_SWEEP, room);
        float clear = Math.min(sweep, CRAWL_CLEAR);
        float lift = CRAWL_LIFT * smooth((sweep - CRAWL_CLEAR_LO) / (CRAWL_CLEAR - CRAWL_CLEAR_LO));
        float[] k = CRAWL_KEYS;
        float phi;
        float lam;
        if (u < k[0]) {
            phi = sweep * MathHelper.sin(u / k[0] * (float) Math.PI / 2.0F);
            lam = 0.0F;
        } else if (u < k[1]) {
            phi = sweep;
            lam = lift * smooth((u - k[0]) / (k[1] - k[0]));
        } else if (u < k[2]) {
            phi = sweep + (clear - sweep) * smooth((u - k[1]) / (k[2] - k[1]));
            lam = lift;
        } else if (u < k[3]) {
            phi = clear;
            lam = lift * (1.0F - smooth((u - k[2]) / (k[3] - k[2])));
        } else {
            phi = clear * (1.0F - smooth((u - k[3]) / (1.0F - k[3])));
            lam = 0.0F;
        }
        phi *= amount;
        lam *= amount;
        float tight = 1.0F - smooth(sweep / CRAWL_CLEAR_LO);

        arm.rotateAngleX = (float) -Math.PI - lam;
        arm.rotateAngleY = 0.0F;
        arm.rotateAngleZ = side * (PRONE_ARM_IN - phi + pull * tight * PRONE_ARM_PULL);
        // Lifting tips the top of the arm (above the shoulder, 3px with armor) toward the ground: raise the
        // shoulder to match, and move it out a little so it stays clear of the jaw
        arm.rotationPointZ = 3.0F * (MathHelper.sin(lam) + MathHelper.cos(lam) - 1.0F);
        arm.rotationPointX = -side * (5.0F + CRAWL_SHRUG * lam / CRAWL_LIFT);
    }

    private static void crawlLeg(ModelRenderer leg, float side, float kick) {
        leg.rotateAngleX = kick;
        leg.rotateAngleY = 0.0F;
        leg.rotateAngleZ = side * PRONE_LEG_SPREAD;
        // Kicking up tips the top of the leg (above the hip) down a little: lift the hip to match
        leg.rotationPointZ = Math.max(0.0F, MathHelper.sin(kick) + 3.0F * MathHelper.cos(kick) - 3.0F);
    }

    private static float smooth(float t) {
        t = MathHelper.clamp_float(t, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static boolean wearsArmor(EntityPlayer player) {
        // Boots, leggings, chestplate: the pieces that can touch the ground in a pose
        for (int slot = 0; slot < 3; slot++) {
            if (player.getCurrentArmor(slot) != null) {
                return true;
            }
        }
        return false;
    }

    /** Same as vanilla's RendererLivingEntity.interpolateRotation. */
    static float interpolateRotation(float prev, float now, float partialTicks) {
        float delta = now - prev;
        while (delta < -180.0F) {
            delta += 360.0F;
        }
        while (delta >= 180.0F) {
            delta -= 360.0F;
        }
        return prev + partialTicks * delta;
    }
}
