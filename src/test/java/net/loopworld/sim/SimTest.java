package net.loopworld.sim;

import net.loopworld.LoopConfig;

import java.io.*;
import java.nio.file.*;

/**
 * Standalone smoke tests for the plain-Java part of the mod (no Minecraft, no JUnit).
 *
 *   javac -d out $(find src/main/java/net/loopworld/sim src/main/java/net/loopworld/world -name '*.java') \
 *         src/main/java/net/loopworld/LoopConfig.java src/test/java/net/loopworld/sim/SimTest.java
 *   java -cp out net.loopworld.sim.SimTest
 */
public final class SimTest {
    private static int failures = 0;

    public static void main(String[] args) throws Exception {
        breedingSeasonSanity();
        migrationConserves();
        birdsRecoverAfterHunt();
        birdCapacityRespected();
        configDefaultsAndOverrides();
        saveRoundTrip();
        compositionMemory();
        migrationMixesComposition();
        spawnBiasSampling();
        compositionSaveRoundTrip();
        idListParsing();
        System.out.println(failures == 0 ? "ALL TESTS PASSED" : failures + " TEST(S) FAILED");
        if (failures > 0) System.exit(1);
    }

    // ---- helpers ----
    private static void check(boolean ok, String what) {
        System.out.println((ok ? "  PASS  " : "  FAIL  ") + what);
        if (!ok) failures++;
    }

    private static void runDays(EcologyGrid g, double days, double startDay, double yearDays) {
        for (double d = 0; d < days; d += 0.25) {
            g.step(0.25, ((startDay + d) % yearDays) / yearDays);
        }
    }

    // ---- tests ----
    private static void breedingSeasonSanity() {
        System.out.println("breedingSeason: hemisphere-aware spring/summer window");
        check(Climate.breedingSeason(2, 8, 0.25) == 1.0, "northern row peaks at northern summer solstice");
        check(Climate.breedingSeason(2, 8, 0.75) == 0.0, "northern row zero at northern winter solstice");
        check(Climate.breedingSeason(6, 8, 0.75) == 1.0, "southern row peaks half a year later");
        check(Climate.breedingSeason(2, 8, 0.0) < 1e-9 && Climate.breedingSeason(2, 8, 0.5) < 1e-9,
                "equinoxes: no breeding");
    }

    private static void migrationConserves() {
        System.out.println("migration: with demography disabled, movement alone conserves every species total");
        EcologyParams p = new EcologyParams();
        p.herbBirth = 0; p.herbDeath = 0; p.killPerPred = 0; p.predConversion = 0; p.predDeath = 0;
        p.birdBirth = 0; p.birdDeath = 0; p.birdColdDeath = 0;
        EcologyGrid g = new EcologyGrid(24, 256, 7, p);
        double h0 = g.total(Species.HERBIVORE), pr0 = g.total(Species.PREDATOR), b0 = g.total(Species.BIRD);
        runDays(g, 40, 0, 108);
        check(Math.abs(g.total(Species.HERBIVORE) - h0) < 1e-6, "herbivore total conserved (" + h0 + ")");
        check(Math.abs(g.total(Species.PREDATOR) - pr0) < 1e-6, "predator total conserved (" + pr0 + ")");
        check(Math.abs(g.total(Species.BIRD) - b0) < 1e-6, "bird total conserved (" + b0 + ")");
    }

    private static void birdsRecoverAfterHunt() {
        System.out.println("birds: hunted region and world total recover over seasons, gradually");
        EcologyGrid g = new EcologyGrid(24, 256, 42, new EcologyParams());
        runDays(g, 216, 0, 108);                                   // two years to settle
        int n = g.n;
        double world0 = g.total(Species.BIRD);
        double region0 = 0;
        for (int z = 0; z < n / 2; z++) for (int x = 0; x < n / 2; x++) region0 += g.get(Species.BIRD, z * n + x);
        check(world0 > 0 && region0 > 0, "population alive before hunt (world " + round(world0) + ", region " + round(region0) + ")");

        // Hunt the whole quarter-world to zero, the way repeated kills would.
        for (int z = 0; z < n / 2; z++) for (int x = 0; x < n / 2; x++) g.set(Species.BIRD, z * n + x, 0);
        double world1 = g.total(Species.BIRD);
        check(Math.abs(world1 - (world0 - region0)) < 1e-9, "hunt removes exactly the hunted birds");

        runDays(g, 1, 216, 108);                                   // one day later
        double region1d = region(g, n);
        check(region1d < 0.35 * region0, "refill is gradual, not instant (day 1: " + round(region1d) + " vs " + round(region0) + ")");

        runDays(g, 324, 217, 108);                                 // three years later
        double world2 = g.total(Species.BIRD), region2 = region(g, n);
        check(world2 > world1 + 0.6 * (world0 - world1),
                "world total recovers (" + round(world1) + " -> " + round(world2) + ", was " + round(world0) + ")");
        check(region2 > 0.5 * region0, "hunted region recovers (" + round(region2) + " vs " + round(region0) + ")");
        double sumK = 0; for (int i = 0; i < n * n; i++) sumK += g.birdCapacity(i);
        check(world2 < sumK, "no population explosion (world " + round(world2) + " < sum of capacities " + round(sumK) + ")");
    }

    private static double region(EcologyGrid g, int n) {
        double t = 0;
        for (int z = 0; z < n / 2; z++) for (int x = 0; x < n / 2; x++) t += g.get(Species.BIRD, z * n + x);
        return t;
    }

    private static void birdCapacityRespected() {
        System.out.println("birds: births never exceed the cell carrying capacity (isolated cell, no migration)");
        EcologyGrid g = new EcologyGrid(8, 256, 11, new EcologyParams());
        int c = g.cell(2, 2);                                      // mild row: warm summers, near-freezing winters
        g.setFrozen(g.cell(3, 2), true); g.setFrozen(g.cell(1, 2), true);
        g.setFrozen(g.cell(2, 3), true); g.setFrozen(g.cell(2, 1), true);
        g.set(Species.HERBIVORE, c, 0); g.set(Species.PREDATOR, c, 0);   // isolate bird dynamics
        g.set(Species.BIRD, c, 0.5);                               // start from a surviving pair
        double K = g.birdCapacity(c), max = 0;
        for (double d = 0; d < 324; d += 0.25) {
            g.step(0.25, (d % 108) / 108);
            max = Math.max(max, g.get(Species.BIRD, c));
        }
        System.out.println("        K=" + round(K) + " observed peak=" + round(max) + " final=" + round(g.get(Species.BIRD, c)));
        check(max <= K + 1e-9, "peak never exceeds carrying capacity");
        check(max >= 0.3 * K, "population actually breeds up toward capacity");
        check(g.get(Species.BIRD, c) > 0, "population persists across winters");
    }

    private static void configDefaultsAndOverrides() throws IOException {
        System.out.println("config: 20k default world, settable size, sim.* overrides, validation");
        Path dir = Files.createTempDirectory("loopworld-test");
        Path file = dir.resolve("loopworld.properties");
        LoopConfig def = LoopConfig.load(file);
        check(def.worldSizeBlocks == 20480, "default world is 20480x20480 blocks (20k)");
        check(def.worldSizeBlocks % (def.cellChunks * 16) == 0, "default tiles exactly into cells");
        check(def.sim.birdBirth == 0.25 && def.sim.birdCapacity == 24, "bird demography defaults present");

        Files.writeString(file, "worldSizeBlocks=20000\nsim.birdBirth=0.2\nsim.birdCapacity=30\n");
        LoopConfig c = LoopConfig.load(file);
        check(c.worldSizeBlocks == 20224, "20000 rounded up to a whole number of 256-block cells (20224)");
        check(c.sim.birdBirth == 0.2 && c.sim.birdCapacity == 30, "sim.* overrides applied");

        Files.writeString(file, "cellChunks=0\nworldSizeBlocks=20480\n");
        LoopConfig tiny = LoopConfig.load(file);
        check(tiny.cellChunks == 1, "cellChunks clamped to >= 1");

        Files.writeString(file, "worldSizeBlocks=65536\ncellChunks=16\n");
        LoopConfig big = LoopConfig.load(file);
        check(big.worldSizeBlocks == 65536 && big.worldSizeBlocks / 256 == 256, "64k world settable (256x256 cells)");
    }

    private static void saveRoundTrip() throws IOException {
        System.out.println("persistence: write/read round-trip keeps every population");
        EcologyGrid g = new EcologyGrid(16, 256, 3, new EcologyParams());
        runDays(g, 30, 0, 108);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) { g.write(out); }
        EcologyGrid g2 = new EcologyGrid(16, 256, 999, new EcologyParams());
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bos.toByteArray()))) { g2.read(in); }
        boolean same = true;
        for (Species s : Species.values()) same &= Math.abs(g.total(s) - g2.total(s)) < 1e-9;
        for (int i = 0; i < g.n * g.n; i++) same &= g.veg(i) == g2.veg(i);
        check(same, "all populations and vegetation identical after round-trip");
    }

    // ---- composition memory & biased spawns ----

    private static EcologyGrid variantGrid(int n, long seed) {
        java.util.Map<Species, java.util.List<String>> variants = new java.util.EnumMap<>(Species.class);
        variants.put(Species.HERBIVORE, java.util.List.of("minecraft:cow", "minecraft:sheep"));
        variants.put(Species.BIRD, java.util.List.of("minecraft:parrot", "naturalist:duck"));
        return new EcologyGrid(n, 256, seed, new EcologyParams(), variants);
    }

    private static void compositionMemory() {
        System.out.println("composition: deaths update the mix; a wiped cell remembers what lived there");
        EcologyGrid g = variantGrid(4, 1);
        int c = g.cell(0, 0);
        g.set(Species.HERBIVORE, c, 10);
        g.setLiveComposition(Species.HERBIVORE, c, java.util.Map.of("minecraft:cow", 4, "minecraft:sheep", 6));
        g.recordDeath(Species.HERBIVORE, c, "minecraft:cow");
        check(Math.abs(g.get(Species.HERBIVORE, c) - 9) < 1e-9, "death decrements the pool");
        check(Math.abs(g.composition(Species.HERBIVORE, c).get("minecraft:cow") - 3.0 / 9) < 1e-9,
                "dead type's share removed (4 cows -> 3 of 9)");
        for (int i = 0; i < 9; i++) g.recordDeath(Species.HERBIVORE, c, i < 3 ? "minecraft:cow" : "minecraft:sheep");
        check(g.get(Species.HERBIVORE, c) == 0, "cell hunted to zero");
        check(g.composition(Species.HERBIVORE, c).getOrDefault("minecraft:sheep", 0.0) > 0.99,
                "wiped cell remembers it was a sheep pasture");
        g.setLiveComposition(Species.HERBIVORE, c, java.util.Map.of());   // mirroring zero live keeps memory
        check(g.composition(Species.HERBIVORE, c).getOrDefault("minecraft:sheep", 0.0) > 0.99,
                "mirroring an empty cell does not erase the memory");
    }

    private static void migrationMixesComposition() {
        System.out.println("composition: migrants carry their home mix into neighbouring cells");
        EcologyParams p = new EcologyParams();
        p.herbBirth = 0; p.herbDeath = 0; p.killPerPred = 0; p.predDeath = 0;   // isolate migration
        java.util.Map<Species, java.util.List<String>> variants = new java.util.EnumMap<>(Species.class);
        variants.put(Species.HERBIVORE, java.util.List.of("minecraft:cow", "minecraft:sheep"));
        EcologyGrid g = new EcologyGrid(4, 256, 2, p, variants);
        int a = g.cell(0, 0), b = g.cell(1, 0);
        for (int i = 0; i < g.n * g.n; i++) { g.setFrozen(i, true); g.set(Species.HERBIVORE, i, 0); }
        g.setFrozen(a, false); g.setFrozen(b, false);                            // only these two exchange animals
        g.set(Species.HERBIVORE, a, 10); g.setLiveComposition(Species.HERBIVORE, a, java.util.Map.of("minecraft:sheep", 10));
        g.set(Species.HERBIVORE, b, 10); g.setLiveComposition(Species.HERBIVORE, b, java.util.Map.of("minecraft:cow", 10));
        runDays(g, 20, 0, 108);
        double aCow = g.composition(Species.HERBIVORE, a).getOrDefault("minecraft:cow", 0.0);
        double bSheep = g.composition(Species.HERBIVORE, b).getOrDefault("minecraft:sheep", 0.0);
        check(aCow > 0.05 && bSheep > 0.05, "both cells become mixed (cow into sheep cell: " + round(aCow) + ")");
        check(Math.abs(g.total(Species.HERBIVORE) - 20) < 1e-6, "migration still conserves the pool");
        double sumA = 0, sumB = 0;
        for (double v : g.composition(Species.HERBIVORE, a).values()) sumA += v;
        for (double v : g.composition(Species.HERBIVORE, b).values()) sumB += v;
        check(Math.abs(sumA - 1) < 1e-9 && Math.abs(sumB - 1) < 1e-9, "fractions stay normalized");
    }

    private static void spawnBiasSampling() {
        System.out.println("spawn bias: picks follow remembered fractions, uniform fallback when unknown");
        java.util.Random rng = new java.util.Random(9);
        java.util.List<String> avail = java.util.List.of("minecraft:cow", "minecraft:sheep");
        int sheep = 0, N = 20000;
        for (int i = 0; i < N; i++) {
            String id = SpawnBias.pick(java.util.Map.of("minecraft:sheep", 0.9, "minecraft:cow", 0.1), avail, rng);
            if ("minecraft:sheep".equals(id)) sheep++;
        }
        check(Math.abs(sheep / (double) N - 0.9) < 0.02, "90% sheep memory -> ~90% sheep spawns (" + sheep + "/" + N + ")");
        int cow = 0;
        for (int i = 0; i < N; i++) {
            if ("minecraft:cow".equals(SpawnBias.pick(java.util.Map.of(), avail, rng))) cow++;
        }
        check(Math.abs(cow / (double) N - 0.5) < 0.03, "no memory -> uniform fallback");
        String id = SpawnBias.pick(java.util.Map.of("naturalist:deer", 1.0), avail, rng);   // remembered mod gone
        check(avail.contains(id), "memory of an uninstalled mod's animal falls back to available types");
    }

    private static void compositionSaveRoundTrip() throws IOException {
        System.out.println("persistence: composition memory survives save/load (format LWE2)");
        EcologyGrid g = variantGrid(4, 3);
        int c = g.cell(1, 1);
        g.set(Species.HERBIVORE, c, 8);
        g.setLiveComposition(Species.HERBIVORE, c, java.util.Map.of("minecraft:sheep", 8));
        for (int i = 0; i < 8; i++) g.recordDeath(Species.HERBIVORE, c, "minecraft:sheep");   // wipe, keep memory
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) { g.write(out); }
        EcologyGrid g2 = variantGrid(4, 999);
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bos.toByteArray()))) { g2.read(in); }
        check(g2.get(Species.HERBIVORE, c) == 0
                && g2.composition(Species.HERBIVORE, c).getOrDefault("minecraft:sheep", 0.0) > 0.99,
                "wiped sheep pasture still remembers sheep after reload");
    }

    private static void idListParsing() {
        System.out.println("config: id list parsing");
        java.util.List<String> ids = LoopConfig.idList(" minecraft:cow , minecraft:sheep,,minecraft:cow, ");
        check(ids.equals(java.util.List.of("minecraft:cow", "minecraft:sheep")), "trims, drops blanks and duplicates");
    }

    private static String round(double v) { return String.format("%.1f", v); }
}
