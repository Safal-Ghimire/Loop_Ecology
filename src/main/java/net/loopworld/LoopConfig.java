package net.loopworld;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;

/** Plain .properties config (config/loopworld.properties). No extra libraries needed. */
public final class LoopConfig {
    public int worldSizeBlocks = 8192;     // must match the wrap mod's world size (Toroidal World etc.)
    public int cellChunks = 16;            // ecology cell = cellChunks x cellChunks chunks
    public double yearLengthDays = 108;    // match Serene Seasons (27-day seasons) if you use it
    public int stepTicks = 1200;           // run the coarse sim every 1200 ticks (1 minute)
    public int activateRadiusCells = 1;    // real entities within this many cells of a player
    public int deactivateMarginCells = 1;  // hysteresis
    public boolean materializeEntities = false; // off until the spawn adapter is finished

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
            pr.setProperty("worldSizeBlocks", "" + c.worldSizeBlocks);
            pr.setProperty("cellChunks", "" + c.cellChunks);
            pr.setProperty("yearLengthDays", "" + c.yearLengthDays);
            pr.setProperty("stepTicks", "" + c.stepTicks);
            pr.setProperty("activateRadiusCells", "" + c.activateRadiusCells);
            pr.setProperty("deactivateMarginCells", "" + c.deactivateMarginCells);
            pr.setProperty("materializeEntities", "" + c.materializeEntities);
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(file)) { pr.store(out, "Loop World"); }
        } catch (IOException | NumberFormatException e) {
            LoopWorld.LOGGER.warn("Could not read {}, using defaults: {}", file, e.toString());
        }
        return c;
    }
}
