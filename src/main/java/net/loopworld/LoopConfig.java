package net.loopworld;

import net.loopworld.sim.EcologyParams;

import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.Properties;

/**
 * Plain .properties config (config/loopworld.properties). No extra libraries needed.
 * Any public double field of EcologyParams can be overridden with a "sim.<field>" key,
 * e.g. sim.birdBirth=0.15 or sim.birdCapacity=30. Defaults are written back on first load.
 */
public final class LoopConfig {
    private static final System.Logger LOG = System.getLogger("loopworld");

    public int worldSizeBlocks = 20480;    // 20k x 20k blocks; must match the wrap mod's world size (Toroidal World etc.)
    public int cellChunks = 16;            // ecology cell = cellChunks x cellChunks chunks
    public double yearLengthDays = 108;    // match Serene Seasons (27-day seasons) if you use it
    public int stepTicks = 1200;           // run the coarse sim every 1200 ticks (1 minute)
    public int activateRadiusCells = 1;    // real entities within this many cells of a player
    public int deactivateMarginCells = 1;  // hysteresis
    public boolean materializeEntities = false; // spawn/despawn real entities around players (needs the entity adapter)

    // Which entity types count as which species. Comma-separated registry ids; ids from mods
    // that are not installed are skipped with a warning. Extend these for Realistic Wildlife etc.
    public String herbivoreEntityIds = "minecraft:cow,minecraft:sheep,minecraft:pig,minecraft:goat,minecraft:rabbit";
    public String predatorEntityIds = "minecraft:wolf";
    public String birdEntityIds = "minecraft:parrot,naturalist:duck,naturalist:cardinal,naturalist:bluejay,"
            + "naturalist:canary,naturalist:robin,naturalist:finch,naturalist:sparrow,naturalist:vulture";

    // Herding: a gentle "rejoin the herd" AI goal, only for animals that actually herd.
    // It never overrides panic, breeding, following parents or attacking. Add mod herd animals here.
    public boolean herdingEnabled = true;
    public String herdingEntityIds = "minecraft:cow,minecraft:sheep,minecraft:goat,minecraft:horse,"
            + "naturalist:deer,naturalist:boar,naturalist:zebra,naturalist:giraffe,naturalist:elephant,"
            + "naturalist:hippo,naturalist:rhino";
    public double herdingRadiusBlocks = 24;   // how far an animal looks for herd-mates

    /** Sim constants, with any sim.* overrides from the file already applied. */
    public final EcologyParams sim = new EcologyParams();

    public static LoopConfig load(Path file) {
        LoopConfig c = new LoopConfig();
        Properties pr = new Properties();
        try {
            if (Files.exists(file)) try (InputStream in = Files.newInputStream(file)) { pr.load(in); }
            c.worldSizeBlocks = Integer.parseInt(pr.getProperty("worldSizeBlocks", "" + c.worldSizeBlocks));
            c.cellChunks = Integer.parseInt(pr.getProperty("cellChunks", "" + c.cellChunks));
            c.yearLengthDays = Double.parseDouble(pr.getProperty("yearLengthDays", "" + c.yearLengthDays));
            c.stepTicks = Integer.parseInt(pr.getProperty("stepTicks", "" + c.stepTicks));
            c.activateRadiusCells = Integer.parseInt(pr.getProperty("activateRadiusCells", "" + c.activateRadiusCells));
            c.deactivateMarginCells = Integer.parseInt(pr.getProperty("deactivateMarginCells", "" + c.deactivateMarginCells));
            c.materializeEntities = Boolean.parseBoolean(pr.getProperty("materializeEntities", "" + c.materializeEntities));
            c.herbivoreEntityIds = pr.getProperty("herbivoreEntityIds", c.herbivoreEntityIds);
            c.predatorEntityIds = pr.getProperty("predatorEntityIds", c.predatorEntityIds);
            c.birdEntityIds = pr.getProperty("birdEntityIds", c.birdEntityIds);

            // sim.* overrides for every tunable ecology constant
            for (Field f : EcologyParams.class.getFields()) {
                if (f.getType() != double.class) continue;
                String key = "sim." + f.getName();
                try {
                    double v = Double.parseDouble(pr.getProperty(key, "" + f.getDouble(c.sim)));
                    f.setDouble(c.sim, v);
                    pr.setProperty(key, "" + v);
                } catch (NumberFormatException e) {
                    LOG.log(System.Logger.Level.WARNING, "Bad value for " + key + ", keeping default");
                }
            }

            c.validate();
            pr.setProperty("worldSizeBlocks", "" + c.worldSizeBlocks);
            pr.setProperty("cellChunks", "" + c.cellChunks);
            pr.setProperty("yearLengthDays", "" + c.yearLengthDays);
            pr.setProperty("stepTicks", "" + c.stepTicks);
            pr.setProperty("activateRadiusCells", "" + c.activateRadiusCells);
            pr.setProperty("deactivateMarginCells", "" + c.deactivateMarginCells);
            pr.setProperty("materializeEntities", "" + c.materializeEntities);
            pr.setProperty("herbivoreEntityIds", c.herbivoreEntityIds);
            pr.setProperty("predatorEntityIds", c.predatorEntityIds);
            pr.setProperty("birdEntityIds", c.birdEntityIds);
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(file)) { pr.store(out, "Loop World"); }
        } catch (IOException | NumberFormatException | IllegalAccessException e) {
            LOG.log(System.Logger.Level.WARNING, "Could not read " + file + ", using defaults: " + e);
        }
        return c;
    }

    /** Keep the world a sane torus: cells tile it exactly, grid stays between 2x2 and 1024x1024 cells. */
    void validate() {
        cellChunks = Math.max(1, Math.min(64, cellChunks));
        int cellBlocks = cellChunks * 16;
        int min = 2 * cellBlocks, max = 1024 * cellBlocks;
        if (worldSizeBlocks < min || worldSizeBlocks > max) {
            int clamped = Math.max(min, Math.min(max, worldSizeBlocks));
            LOG.log(System.Logger.Level.WARNING, "worldSizeBlocks " + worldSizeBlocks + " out of range [" + min + ".." + max + "], using " + clamped);
            worldSizeBlocks = clamped;
        }
        int rem = worldSizeBlocks % cellBlocks;
        if (rem != 0) {
            int rounded = worldSizeBlocks + cellBlocks - rem;
            LOG.log(System.Logger.Level.WARNING, "worldSizeBlocks must be a multiple of " + cellBlocks
                    + " (cellChunks*16); rounding " + worldSizeBlocks + " up to " + rounded);
            worldSizeBlocks = rounded;
        }
        if (yearLengthDays < 4) yearLengthDays = 4;
        if (stepTicks < 20) stepTicks = 20;
        if (activateRadiusCells < 0) activateRadiusCells = 0;
        if (deactivateMarginCells < 0) deactivateMarginCells = 0;
        herdingRadiusBlocks = Math.max(8, Math.min(64, herdingRadiusBlocks));
    }

    /** Split a comma-separated id list: trimmed, no blanks, no duplicates, order preserved. */
    public static java.util.List<String> idList(String ids) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String id : ids.split(",")) {
            id = id.trim();
            if (!id.isEmpty() && !out.contains(id)) out.add(id);
        }
        return out;
    }
}
