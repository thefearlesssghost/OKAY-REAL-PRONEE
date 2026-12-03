package com.pronemod.events;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

/** What kind of country a place is, in the few words the event scenarios care about. */
public final class BiomeKind {
    /** Every value {@link #of} can return (the scenario files and the checker use the same words). */
    public static final List<String> ALL = List.of("plains", "forest", "desert", "snow", "taiga", "savanna",
            "jungle", "swamp", "badlands", "mountain", "shore");

    private BiomeKind() {
    }

    public static String of(ServerLevel level, BlockPos pos) {
        Holder<Biome> b = level.getBiome(pos);
        if (b.is(Biomes.DESERT)) {
            return "desert";
        }
        if (b.is(BiomeTags.IS_BADLANDS)) {
            return "badlands";
        }
        if (b.is(BiomeTags.IS_JUNGLE)) {
            return "jungle";
        }
        if (b.is(Biomes.SWAMP) || b.is(Biomes.MANGROVE_SWAMP)) {
            return "swamp";
        }
        if (b.is(BiomeTags.IS_SAVANNA)) {
            return "savanna";
        }
        if (b.value().coldEnoughToSnow(pos)) {
            return b.is(BiomeTags.IS_TAIGA) ? "taiga" : "snow";
        }
        if (b.is(BiomeTags.IS_TAIGA)) {
            return "taiga";
        }
        if (b.is(BiomeTags.IS_MOUNTAIN)) {
            return "mountain";
        }
        if (b.is(BiomeTags.IS_BEACH) || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_OCEAN)) {
            return "shore";
        }
        if (b.is(BiomeTags.IS_FOREST)) {
            return "forest";
        }
        return "plains";
    }
}
