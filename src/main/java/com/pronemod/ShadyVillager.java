package com.pronemod;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The Shady Villager: a cloaked dealer who turns up at the edge of a village at night, pitches you a deal from a
 * distance, and leaves again. He's a Villager underneath (so Greet, Antagonize and moods all work on him), but he
 * has no village life: no beds, no jobs, no schedule. He just stands there and tries to get your attention.
 * He only runs when you hit him.
 */
public class ShadyVillager extends Villager {
    /** The kinds of dealer: how he talks, how he looks (a skin each), how pushy and how easy to haggle with. */
    public static final String[] TYPES = {"smooth", "twitchy", "showman"};
    private static final EntityDataAccessor<Integer> DATA_TYPE =
            SynchedEntityData.defineId(ShadyVillager.class, EntityDataSerializers.INT);
    private static final Random RAND = new Random();

    public int shadiness = 0;
    public long seed;
    public int[] stock = new int[0];
    /** Per offer: 0 untouched, 1 haggled down, 2 haggled up, 3 pulled from sale. */
    public int[] haggle = new int[0];
    private List<ShadyDeals.Offer> offers;

    private int life;
    private int fleeTicks;
    private boolean leaving;
    private int leaveTicks;
    private Vec3 fleeFrom = Vec3.ZERO;
    /** Walking over to someone he's pitching: who, and for how much longer. */
    private UUID approaching;
    private int approachTicks;
    /** What each player just bought from him (for the follow-up chat), by player. */
    private final Map<UUID, ShadyDeals.Purchase> purchases = new HashMap<>();

    public Map<UUID, ShadyDeals.Purchase> purchases() {
        return purchases;
    }
    /** Per player: [stage, next tick]. Stage 0 = not pitched yet, 1 = introduced, 2 and 3 = nudged. */
    private final Map<UUID, int[]> pitched = new HashMap<>();

    public ShadyVillager(EntityType<? extends Villager> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_TYPE, 0);
    }

    /** 0 smooth (purple cloak), 1 twitchy (olive hood, red blindfold), 2 showman (burgundy coat, white blindfold). */
    public int dealerType() {
        return Mth.clamp(this.entityData.get(DATA_TYPE), 0, TYPES.length - 1);
    }

    public String typeName() {
        return TYPES[dealerType()];
    }

    /** How long he hangs around (ticks) while nobody is close. */
    private int lifeTicks() {
        return dealerType() == 1 ? 8000 : dealerType() == 2 ? 14000 : 12000;
    }

    private double introRange() {
        return dealerType() == 1 ? 12.0D : dealerType() == 2 ? 18.0D : 14.0D;
    }

    /** Pushy dealers come to you. Fixed per dealer (from his id): showmen always, smooth often, twitchy rarely. */
    private boolean isPushy() {
        int chance = dealerType() == 1 ? 10 : dealerType() == 2 ? 100 : 40;
        return Math.floorMod(getUUID().hashCode(), 100) < chance;
    }

    /** Rolls how shady he is (1 to 5) and what he has. */
    public void setup(int level) {
        this.shadiness = level;
        this.entityData.set(DATA_TYPE, RAND.nextInt(TYPES.length));
        this.seed = RAND.nextLong() | 1L;
        this.offers = null;
        this.stock = new int[0];
        this.haggle = new int[0];
    }

    public List<ShadyDeals.Offer> offers() {
        if (shadiness == 0) {
            setup(ShadyDeals.rollShadiness(RAND));
        }
        if (offers == null) {
            offers = ShadyDeals.generate(seed, shadiness);
        }
        if (stock.length != offers.size()) {
            stock = new int[offers.size()];
            haggle = new int[offers.size()];
            for (int i = 0; i < stock.length; i++) {
                stock[i] = offers.get(i).stock;
            }
        }
        return offers;
    }

    /**
     * Villager names itself "entity.<type>.<profession>", which for him would be the untranslated
     * "entity.pronemod.shady_villager.none". He has no profession: just "Shady Villager".
     */
    @Override
    protected Component getTypeName() {
        return this.getType().getDescription();
    }

    public boolean isFleeing() {
        return fleeTicks > 0 || leaving;
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        // The deal screen opens from the server's interact event; never the vanilla trading screen.
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    @Override
    protected void customServerAiStep() {
        // No village brain at all: just his own little routine.
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }
        if (leaving) {
            if (--leaveTicks <= 0) {
                vanish(server);
            }
            return;
        }
        if (fleeTicks > 0) {
            fleeTicks--;
            if (tickCount % 8 == 0) {
                Vec3 away = DefaultRandomPos.getPosAway(this, 24, 8, fleeFrom);
                if (away != null) {
                    getNavigation().moveTo(away.x, away.y, away.z, 1.3D);
                }
            }
            if (fleeTicks == 0) {
                vanish(server);
            }
            return;
        }
        Player nearest = server.getNearestPlayer(this, 24.0D);
        if (nearest == null || nearest.distanceToSqr(this) > 36.0D) {
            life++;
        }
        if (life >= lifeTicks()) {
            leaving = true;
            leaveTicks = 50;
            if (nearest != null && nearest.distanceToSqr(this) < 400.0D) {
                VillagerChat.shadySay(this, ShadyDialogue.pick("leave", typeName(), nearest.getName().getString()));
            }
            return;
        }
        if (tickCount % 10 == 0) {
            pitchNearby(server);
        }
        if (approaching != null) {
            approach(server);
        }
    }

    /** Walks up to the player he's pitching, and stops a few blocks short. */
    private void approach(ServerLevel server) {
        Player target = server.getPlayerByUUID(approaching);
        if (target == null || !target.isAlive() || --approachTicks <= 0 || target.distanceToSqr(this) > 400.0D) {
            approaching = null;
            getNavigation().stop();
            return;
        }
        getLookControl().setLookAt(target, 30.0F, 30.0F);
        if (target.distanceToSqr(this) <= 9.0D) {
            approaching = null;
            getNavigation().stop();
            VillagerChat.shadySay(this, ShadyDialogue.pick("arrive", typeName(), target.getName().getString()));
        } else if (tickCount % 10 == 0) {
            getNavigation().moveTo(target, 0.55D);
        }
    }

    private void startApproach(ServerPlayer player) {
        approaching = player.getUUID();
        approachTicks = 300;
        VillagerChat.shadySay(this, ShadyDialogue.pick("approach", typeName(), player.getName().getString()));
    }

    /** Spots you, calls you over, and keeps at it (twice) if you hang back. */
    private void pitchNearby(ServerLevel server) {
        ServerPlayer closest = null;
        double best = Double.MAX_VALUE;
        for (ServerPlayer p : server.players()) {
            double d = p.distanceToSqr(this);
            if (p.isSpectator() || !p.isAlive() || d > introRange() * introRange() || d >= best) {
                continue;
            }
            if (d > 49.0D && !hasLineOfSight(p)) {
                continue;
            }
            closest = p;
            best = d;
        }
        if (closest == null) {
            return;
        }
        getLookControl().setLookAt(closest, 30.0F, 30.0F);
        int[] state = pitched.computeIfAbsent(closest.getUUID(), k -> new int[] {0, 0});
        String name = closest.getName().getString();
        if (state[0] == 0) {
            VillagerChat.shadySay(this, ShadyDialogue.pick("intro", typeName(), name));
            state[0] = 1;
            state[1] = tickCount + (isPushy() ? 140 : 260);
        } else if (state[0] < 3 && tickCount >= state[1] && best > 25.0D && approaching == null) {
            // You're hanging back. Pushy ones come over (and sometimes the others do too); else he calls again.
            if (isPushy() || RAND.nextInt(100) < 35) {
                startApproach(closest);
            } else {
                VillagerChat.shadySay(this, ShadyDialogue.pick("nudge", typeName(), name));
            }
            state[0]++;
            state[1] = tickCount + 500;
        }
    }

    /** You hit him: the only thing that makes him run. */
    public void startFleeing(Player attacker) {
        if (fleeTicks > 0 || leaving) {
            return;
        }
        fleeFrom = attacker.position();
        fleeTicks = 70;
        approaching = null;
        VillagerChat.shadySay(this, ShadyDialogue.pick("hit", typeName(), attacker.getName().getString()));
    }

    private void vanish(ServerLevel server) {
        server.sendParticles(ParticleTypes.POOF, getX(), getY() + 1.0D, getZ(), 24, 0.3D, 0.6D, 0.3D, 0.02D);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.NEUTRAL, 0.6F, 1.6F);
        discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        offers();
        tag.putLong("ShadySeed", seed);
        tag.putInt("ShadyLevel", shadiness);
        tag.putInt("ShadyType", dealerType());
        tag.putIntArray("ShadyStock", stock);
        tag.putIntArray("ShadyHaggle", haggle);
        tag.putInt("ShadyLife", life);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("ShadySeed")) {
            seed = tag.getLong("ShadySeed");
            shadiness = tag.getInt("ShadyLevel");
            this.entityData.set(DATA_TYPE, tag.getInt("ShadyType"));
            stock = tag.getIntArray("ShadyStock");
            haggle = tag.getIntArray("ShadyHaggle");
            life = tag.getInt("ShadyLife");
            offers = null;
        }
    }
}
