package com.pronemod.events;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Event achievements. They're ordinary advancements (data/pronemod/advancement/*.json, all with the
 * impossible trigger) that the mod awards by hand, so progress is saved and shown by vanilla.
 */
public final class EventAdvancements {
    private EventAdvancements() {
    }

    /** Awards one criterion of an advancement (a single-criterion one uses "done"). */
    public static void award(ServerPlayer player, String advancement, String criterion) {
        if (player.getServer() == null) {
            return;
        }
        AdvancementHolder holder = player.getServer().getAdvancements()
                .get(ResourceLocation.fromNamespaceAndPath("pronemod", advancement));
        if (holder != null) {
            player.getAdvancements().award(holder, criterion);
        }
    }

    /** A scenario was finished with its villager helped. */
    static void helped(ServerPlayer player, String category, String mechanic) {
        award(player, "first_favor", "done");
        award(player, "jack_of_all_trades", category);
        if (mechanic.equals("carry")) {
            award(player, "errand_runner", "done");
        } else if (mechanic.equals("escort")) {
            award(player, "bodyguard", "done");
        } else if (mechanic.equals("find") && category.equals("mystery")) {
            award(player, "pocket_detective", "done");
        }
    }
}
