package com.pronemod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * An automatic play session, for CI: started only when the environment variable PRONE_SELFTEST=1 is set (the
 * build's "Self-test" step runs a dedicated server that way). It
 * <ol>
 *   <li>checks the bigger-village overrides loaded (size 10) and that each village type generates,</li>
 *   <li>runs the villager spawn boost hundreds of times in a real village and checks it respects the beds,</li>
 *   <li>has a stand-in player greet, antagonize and say goodbye to villagers through the real talk code, with
 *       every line said written down,</li>
 * </ol>
 * then writes selftest-report.md (with "RESULT: PASS" or "RESULT: FAIL") and stops the server.
 */
public final class SelfTest {
    private static final int TALKS = 80;
    private static final int TALK_EVERY = 90;
    private static final Random RAND = new Random(42);

    private static final List<String> report = new ArrayList<>();
    private static final List<String> transcript = new ArrayList<>();
    private static final List<String> failures = new ArrayList<>();

    private static int tick;
    private static int phase;
    private static int waitUntil;
    private static BlockPos village;
    private static FakePlayer player;
    private static int talks;
    private static int talkErrors;
    private static Villager current;
    private static int streak;

    private SelfTest() {
    }

    public static boolean enabled() {
        return "1".equals(System.getenv("PRONE_SELFTEST"));
    }

    public static void register() {
        ProneMod.LOG.info("[selftest] enabled");
        ServerTickEvents.END_SERVER_TICK.register(SelfTest::onTick);
    }

    private static void fail(String why) {
        failures.add(why);
        report.add("- **FAIL** " + why);
        ProneMod.LOG.error("[selftest] FAIL {}", why);
    }

    private static void onTick(MinecraftServer server) {
        tick++;
        if (phase < 0 || tick < waitUntil) {
            return;
        }
        ServerLevel level = server.overworld();
        try {
            switch (phase) {
                case 0 -> {
                    villages(level);
                    if (village == null) {
                        finish(server);
                        return;
                    }
                    // load the village with entities ticking, as if someone were standing there
                    int cx = SectionPos.blockToSectionCoord(village.getX());
                    int cz = SectionPos.blockToSectionCoord(village.getZ());
                    for (int x = -4; x <= 4; x++) {
                        for (int z = -4; z <= 4; z++) {
                            level.setChunkForced(cx + x, cz + z, true);
                        }
                    }
                    phase = 1;
                    waitUntil = tick + 200;
                }
                case 1 -> {
                    boost(level);
                    VillagerChat.transcript = transcript::add;
                    player = FakePlayer.get(level);
                    phase = 2;
                    waitUntil = tick + 20;
                }
                case 2 -> {
                    if (talks >= TALKS) {
                        phase = 3;
                        waitUntil = tick + 160; // let the queued replies come out
                        return;
                    }
                    talkOnce(level);
                    waitUntil = tick + TALK_EVERY;
                }
                case 3 -> {
                    gossipAndApproach(level);
                    phase = 4;
                    waitUntil = tick + 120;
                }
                case 4 -> {
                    VillagerChat.transcript = null;
                    report.add("");
                    report.add("## Talk");
                    report.add(talks + " things said to villagers; " + talkErrors + " errors; " + transcript.size()
                            + " lines came out.");
                    if (talkErrors > 0) {
                        fail(talkErrors + " talk attempts threw (see the log)");
                    }
                    if (transcript.size() < talks) {
                        fail("only " + transcript.size() + " lines came out of " + talks + " talks");
                    }
                    finish(server);
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            ProneMod.LOG.error("[selftest] crashed in phase " + phase, t);
            fail("phase " + phase + " threw " + t);
            finish(server);
        }
    }

    // ---- 1. villages ----

    private static void villages(ServerLevel level) {
        report.add("## Villages");
        Registry<Structure> structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        List<ResourceKey<Structure>> types = List.of(BuiltinStructures.VILLAGE_PLAINS, BuiltinStructures.VILLAGE_DESERT,
                BuiltinStructures.VILLAGE_SAVANNA, BuiltinStructures.VILLAGE_SNOWY, BuiltinStructures.VILLAGE_TAIGA);
        int found = 0;
        for (ResourceKey<Structure> key : types) {
            String name = key.location().getPath();
            Holder.Reference<Structure> holder = structures.getHolderOrThrow(key);
            JsonElement json = Structure.DIRECT_CODEC.encodeStart(ops, holder.value()).result().orElse(null);
            int size = -1;
            int reach = -1;
            if (json instanceof JsonObject o) {
                size = o.has("size") ? o.get("size").getAsInt() : -1;
                reach = o.has("max_distance_from_center") ? o.get("max_distance_from_center").getAsInt() : -1;
            }
            if (size != 10 || reach != 112) {
                fail(name + ": override not applied (size " + size + ", reach " + reach + ")");
            }
            long start = System.currentTimeMillis();
            Pair<BlockPos, Holder<Structure>> at = level.getChunkSource().getGenerator().findNearestMapStructure(
                    level, HolderSet.direct(holder), BlockPos.ZERO, 160, false);
            if (at == null) {
                report.add("- " + name + ": size " + size + ", reach " + reach + "; none within 2,560 blocks of spawn"
                        + " (seed dependent, not a failure)");
                continue;
            }
            BlockPos pos = at.getFirst();
            level.getChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()),
                    ChunkStatus.FULL, true);
            StructureStart s = level.structureManager().getStructureAt(pos, holder.value());
            if (!s.isValid()) {
                // the start sits in its own chunk; getStructureAt wants a block inside a piece
                s = level.structureManager().getStartForStructure(SectionPos.of(pos), holder.value(),
                        level.getChunk(pos));
            }
            if (s == null || !s.isValid()) {
                fail(name + ": found at " + pos.toShortString() + " but no structure generated there");
                continue;
            }
            found++;
            BoundingBox box = s.getBoundingBox();
            report.add("- " + name + ": size " + size + ", reach " + reach + "; generated at " + pos.toShortString()
                    + " with " + s.getPieces().size() + " pieces spanning " + box.getXSpan() + " x " + box.getZSpan()
                    + " blocks (" + (System.currentTimeMillis() - start) + " ms)");
            if (village == null) {
                // the start's y is 0; the village is on the surface
                int x = box.getCenter().getX();
                int z = box.getCenter().getZ();
                level.getChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z), ChunkStatus.FULL, true);
                village = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            }
        }
        if (found == 0) {
            fail("no village of any type generated near spawn");
        }
    }

    // ---- 2. spawn boost ----

    private static void boost(ServerLevel level) {
        report.add("");
        report.add("## Spawn boost");
        // three new beds nobody has claimed yet, so there's room to grow
        BlockPos base = village.above();
        for (int i = 0; i < 3; i++) {
            BlockPos head = base.offset(-4 + 4 * i, 0, 3);
            level.setBlock(head.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(head.south().below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(head.south(), net.minecraft.world.level.block.Blocks.RED_BED.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.BedBlock.FACING, net.minecraft.core.Direction.NORTH)
                    .setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.FOOT), 3);
            level.setBlock(head, net.minecraft.world.level.block.Blocks.RED_BED.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.BedBlock.FACING, net.minecraft.core.Direction.NORTH)
                    .setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD), 3);
        }
        PoiManager poi = level.getPoiManager();
        long beds = poi.getCountInRange(h -> h.is(PoiTypes.HOME), village, 48, PoiManager.Occupancy.ANY);
        long free = poi.getCountInRange(h -> h.is(PoiTypes.HOME), village, 48, PoiManager.Occupancy.HAS_SPACE);
        int before = villagers(level).size();
        int added = 0;
        for (int i = 0; i < 300; i++) {
            if (VillagerBoost.grow(level, village, null) != null) {
                added++;
            }
        }
        int after = villagers(level).size();
        report.add("Beds " + beds + " (" + free + " unclaimed). Villagers " + before + " -> " + after + " after 300 checks ("
                + added + " added).");
        if (after > Math.max(before, beds) || after > 48) {
            fail("spawn boost overfilled the village: " + after + " villagers for " + beds + " beds");
        }
        if (before >= 2 && before < beds && free > 0 && added == 0) {
            report.add("- note: spare beds but nobody added (no room beside a villager, or babies on the way)");
        }
    }

    private static List<Villager> villagers(ServerLevel level) {
        return level.getEntitiesOfClass(Villager.class,
                new net.minecraft.world.phys.AABB(village).inflate(48.0D, 24.0D, 48.0D), Villager::isAlive);
    }

    // ---- 3. talk ----

    private static void talkOnce(ServerLevel level) {
        List<Villager> vs = villagers(level);
        if (vs.isEmpty()) {
            fail("no villagers to talk to");
            talks = TALKS;
            return;
        }
        if (current == null || !current.isAlive() || streak >= 4 + RAND.nextInt(3)) {
            current = vs.get(RAND.nextInt(vs.size()));
            streak = 0;
        }
        streak++;
        Villager v = current;
        player.moveTo(v.getX() + 1.5D, v.getY(), v.getZ() + 0.5D, 0.0F, 0.0F);
        int r = RAND.nextInt(100);
        int action = r < 65 ? TalkPayload.GREET : r < 88 ? TalkPayload.ANTAGONIZE : TalkPayload.GOODBYE;
        transcript.add("");
        transcript.add("> (t" + level.getServer().getTickCount() + ") " + (action == TalkPayload.GREET ? "Greet" : action == TalkPayload.ANTAGONIZE ? "Antagonize"
                : "Goodbye") + " " + v.getVillagerData().getProfession() + " #" + v.getId());
        try {
            VillagerChat.talk(player, v, action);
        } catch (Throwable t) {
            talkErrors++;
            ProneMod.LOG.error("[selftest] talk threw", t);
            transcript.add("!! " + t);
        }
        talks++;
    }

    // ---- 4. gossip and a villager talking first ----

    private static void gossipAndApproach(ServerLevel level) {
        long now = level.getGameTime();
        List<Villager> vs = villagers(level);
        String me = player.getStringUUID();
        int toldFirst = 0;
        for (Villager v : vs) {
            VillagerMemory.Opinion o = VillagerMemory.get(v).opinionOf(me);
            if (o != null && Gossip.news(o, now) != null && Gossip.news(o, now).hops() == 0) {
                toldFirst++;
            }
        }
        // villagers meet around the village over a day; here, one walks over to whoever has the news
        Villager teller = null;
        for (Villager v : vs) {
            Gossip.News n = Gossip.news(VillagerMemory.get(v).opinionOf(me), now);
            if (n != null && n.hops() == 0) {
                teller = v;
                break;
            }
        }
        if (teller != null) {
            for (Villager v : vs) {
                if (v != teller) {
                    v.moveTo(teller.getX() + 1.0D, teller.getY(), teller.getZ(), 0.0F, 0.0F);
                    break;
                }
            }
        }
        transcript.add("");
        transcript.add("> gossip rounds");
        for (int i = 0; i < 20; i++) {
            Gossip.spreadNear(level, village, now);
        }
        int heard = 0;
        for (Villager v : vs) {
            if (Gossip.heard(VillagerMemory.get(v).opinionOf(me), now) != null) {
                heard++;
            }
        }
        report.add("");
        report.add("## Gossip and approach");
        report.add(toldFirst + " villagers had first-hand news about the test player; after 20 rounds " + heard
                + " of " + vs.size() + " had heard it second hand.");
        if (toldFirst > 0 && vs.size() > 2 && heard == 0) {
            fail("gossip never spread");
        }
        // someone who hasn't been talked to comes over
        for (Villager v : vs) {
            if (VillagerMemory.get(v).opinionOf(me) == null) {
                player.moveTo(v.getX() + 1.5D, v.getY(), v.getZ() + 0.5D, 0.0F, 0.0F);
                transcript.add("");
                transcript.add("> approach by " + v.getVillagerData().getProfession() + " #" + v.getId());
                boolean ok = VillagerChat.approach(v, player, now);
                report.add("A villager who hadn't met the player " + (ok ? "started a conversation." : "had nothing to say (no line fit)."));
                break;
            }
        }
    }

    // ---- end ----

    private static void finish(MinecraftServer server) {
        phase = -1;
        List<String> out = new ArrayList<>();
        out.add("# Prone self-test");
        out.add("");
        out.add(failures.isEmpty() ? "RESULT: PASS" : "RESULT: FAIL (" + failures.size() + ")");
        out.add("");
        out.addAll(report);
        out.add("");
        out.add("## Transcript");
        out.addAll(transcript);
        try {
            Files.write(Path.of("selftest-report.md"), out, StandardCharsets.UTF_8);
        } catch (IOException e) {
            ProneMod.LOG.error("[selftest] couldn't write the report", e);
        }
        ProneMod.LOG.info("[selftest] {}", failures.isEmpty() ? "PASS" : "FAIL " + failures);
        server.halt(false);
        // in case something keeps the JVM alive after the server stops
        Thread exit = new Thread(() -> {
            try {
                Thread.sleep(90_000L);
            } catch (InterruptedException ignored) {
            }
            Runtime.getRuntime().halt(0);
        }, "prone-selftest-exit");
        exit.setDaemon(true);
        exit.start();
    }
}
