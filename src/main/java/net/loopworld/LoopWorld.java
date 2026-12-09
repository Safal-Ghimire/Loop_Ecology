package net.loopworld;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.loopworld.sim.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.*;

public class LoopWorld implements ModInitializer {
    public static final String MOD_ID = "loopworld";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private LoopConfig config;
    private EcologyGrid grid;
    private SeasonClock clock;
    private Materializer materializer;
    private final EntityAdapter adapter = new EntityAdapter();
    private Path saveFile;
    private long lastStepTick = 0;

    @Override
    public void onInitialize() {
        config = LoopConfig.load(FabricLoader.getInstance().getConfigDir().resolve("loopworld.properties"));
        clock = new SeasonClock(config.yearLengthDays);
        materializer = new Materializer(System.nanoTime());

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            int cellBlocks = config.cellChunks * 16;
            int n = Math.max(2, config.worldSizeBlocks / cellBlocks);
            grid = new EcologyGrid(n, cellBlocks, server.overworld().getSeed(), new EcologyParams());
            // VERIFY in 26.3: how to get the world folder. In older versions: server.getWorldPath(LevelResource.ROOT)
            saveFile = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("loopworld_ecology.bin");
            if (Files.exists(saveFile)) {
                try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(saveFile)))) {
                    grid.read(in);
                    LOGGER.info("Loaded ecology grid {}x{}", n, n);
                } catch (IOException e) { LOGGER.warn("Ecology save unreadable, starting fresh: {}", e.toString()); }
            }
            EcologyApi.bind(grid);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> save());

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (grid == null) return;
            long now = server.overworld().getGameTime();   // VERIFY name in 26.3 (was getGameTime)
            double phase = clock.yearPhase(now);
            EcologyApi.setYearPhase(phase);
            if (now - lastStepTick < config.stepTicks) return;
            double days = (now - lastStepTick) / 24000.0;
            lastStepTick = now;
            grid.step(days, phase);

            if (config.materializeEntities) {
                var players = server.getPlayerList().getPlayers();
                int[] cells = new int[players.size()];
                for (int i = 0; i < cells.length; i++) cells[i] = grid.cellOfBlock(players.get(i).getX(), players.get(i).getZ());
                materializer.sync(grid, cells, config.activateRadiusCells, config.deactivateMarginCells, adapter);
            }
            if ((now / config.stepTicks) % 60 == 0) {
                LOGGER.info("Ecology [{}]: herbivores {} predators {} birds {}", SeasonClock.name(phase),
                    Math.round(grid.total(Species.HERBIVORE)), Math.round(grid.total(Species.PREDATOR)),
                    Math.round(grid.total(Species.BIRD)));
                save();
            }
        });
    }

    private void save() {
        if (grid == null || saveFile == null) return;
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(saveFile)))) {
            grid.write(out);
        } catch (IOException e) { LOGGER.warn("Could not save ecology grid: {}", e.toString()); }
    }
}
