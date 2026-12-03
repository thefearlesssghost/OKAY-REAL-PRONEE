package com.pronemod.events;

import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import com.pronemod.TalkPayload;

/**
 * A villager alone on the street asking for an emerald. Greet them with an emerald in your hand and they take
 * one (and sometimes give you something lucky back). Antagonize and they sulk off. Left alone, they call out to
 * anyone passing, then give up.
 */
public final class BeggarEvent extends RandomEvent {
    private long nextCall;
    private boolean given;

    public BeggarEvent(net.minecraft.world.entity.npc.Villager villager, long now) {
        super(villager, now, 6000L);
        this.nextCall = now + 60L;
    }

    @Override
    public String id() {
        return "beggar";
    }

    @Override
    protected void tick(ServerLevel level, long now) {
        ServerPlayer near = nearest(level, 16.0D);
        if (near != null) {
            stay();
            villager.getLookControl().setLookAt(near, 30.0F, 30.0F);
            if (!given && now >= nextCall && near.distanceToSqr(villager) < 14.0D * 14.0D) {
                murmur(near, "beg_call", Map.of());
                nextCall = now + 320L + RAND.nextInt(200);
            }
        }
        if (given && now >= nextCall) {
            finish();
        }
    }

    @Override
    protected boolean onTalk(ServerPlayer player, int action, long now) {
        if (given) {
            return false;
        }
        if (action == TalkPayload.ANTAGONIZE) {
            say(player, "beg_refused", Map.of(), 25);
            favor(player, -1);
            finish();
            return true;
        }
        if (action == TalkPayload.GOODBYE) {
            say(player, "beg_bye", Map.of(), 25);
            return true;
        }
        ItemStack held = player.getMainHandItem();
        if (held.is(Items.EMERALD)) {
            if (!player.getAbilities().instabuild) {
                held.shrink(1);
            }
            given = true;
            EventAdvancements.award(player, "kind_stranger", "done");
            say(player, "beg_thanks", Map.of(), 25);
            favor(player, 3);
            if (RAND.nextInt(100) < 30) {
                // a lucky little something back
                ItemStack gift = new ItemStack(Items.GOLD_NUGGET, 1 + RAND.nextInt(2));
                if (!player.addItem(gift) && !gift.isEmpty()) {
                    player.drop(gift, false);
                }
                say(player, "beg_tip", Map.of(), 90);
            }
            nextCall = now + 200L; // then they go about their day
            return true;
        }
        say(player, "beg_ask", Map.of(), 25);
        return true;
    }

    @Override
    protected void timeUp(ServerLevel level, long now) {
        ServerPlayer near = nearest(level, 20.0D);
        if (near != null && !given) {
            murmur(near, "beg_giveup", Map.of());
        }
    }
}
