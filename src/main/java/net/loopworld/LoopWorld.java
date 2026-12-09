package net.loopworld;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.loopworld.sim.*;
import net.minecraft.server.level.ServerLevel;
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
    private EntityAdapter adapter;
    private Path saveFile;
    private long lastStepTick = 0;

    @Override
    public void onInitialize() {
        config = LoopConfig.load(FabricLoader.getInstance().getConfigDir().resolve("loopworld.properties"));
        clock = new SeasonClock(config.yearLengthDays);
        materializer = new Materializer(System.nanoTime());

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ServerLevel level = server.overworld();          // VERIFY in 26.3 (was overworld())
            int cellBlocks = config.cellChunks * 16;
            int n = config.worldSizeBlocks / cellBlocks;     // config.validate() guarantees exact tiling, n in [2..1024]
            grid = new EcologyGrid(n, cellBlocks, level.getSeed(), config.sim);   // VERIFY in 26.3 (was getSeed)
            adapter = new EntityAdapter(level, grid, config);
            // VERIFY in 26.3: how to get the world folder. In older versions: server.getWorldPath(LevelResource.ROOT)
            saveFile = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("loopworld_ecology.bin");
            if (Files.exists(saveFile)) {
                try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(saveFile)))) {
                    grid.read(in);
                    LOGGER.info("Loaded ecology grid {}x{}", n, n);
                } catch (IOException e) { LOGGER.warn("Ecology save unreadable (world size changed?), starting fresh: {}", e.toString()); }
            }
            lastStepTick = level.getGameTime();              // don't replay the world's whole history on first tick
            EcologyApi.bind(grid);
            LOGGER.info("Ecology grid {}x{} cells of {} blocks ({}x{} block world)", n, n, cellBlocks,
                    config.worldSizeBlocks, config.worldSizeBlocks);

            // Kills reach the grid even with materializeEntities=false: when a mapped wild animal dies
            // in an unfrozen cell, decrement that cell's population. Births/migration then regrow it over
            // seasons. Frozen (active) cells are skipped: there the Materializer mirrors the live count.
            // VERIFY in 26.3: Fabric API event (was ServerLivingEntityEvents.AFTER_DEATH)
            ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
                if (grid == null || adapter == null) return;
                if (entity.level() != level) return;                       // overworld only  // VERIFY in 26.3
                Species s = adapter.speciesOf(entity.getType());
                if (s == null || EntityAdapter.owned(entity)) return;      // unmapped or player-owned: not wild ecology
                int c = grid.cellOfBlock(entity.getX(), entity.getZ());    // VERIFY in 26.3 (was getX/getZ)
                if (grid.frozen(c)) return;
                grid.recordDeath(s, c, EntityAdapter.idOf(entity.getType()));   // pool -1, and remember which type died
            });

            // Herding for animals that actually herd: inject a gentle "rejoin the herd" goal.
            // MOVE-flag only, so panic/breeding/follow-parent/attack AI always overrides it.
            if (config.herdingEnabled) {
                Set<EntityType<?>> herdTypes = new HashSet<>();
                for (String id : LoopConfig.idList(config.herdingEntityIds)) {
                    EntityType<?> t = EntityAdapter.resolve(id);
                    if (t != null) herdTypes.add(t);
                }
                // VERIFY in 26.3: Fabric API event (was ServerEntityEvents.ENTITY_LOAD)
                ServerEntityEvents.ENTITY_LOAD.register((entity, lvl) -> {
                    if (lvl != level || !herdTypes.contains(entity.getType())) return;
                    if (entity instanceof Mob mob) {
                        // VERIFY in 26.3: goalSelector (was mob.goalSelector.addGoal(priority, goal))
                        mob.goalSelector.addGoal(5, new HerdingGoal(mob, config.herdingRadiusBlocks, 6.0, 1.0));
                    }
                });
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> save());

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (grid == null) return;
            long now = server.overworld().getGameTime();   // VERIFY name in 26.3 (was getGameTime)
            double phase = clock.yearPhase(now);
            EcologyApi.setYearPhase(phase);
            if (now - lastStepTick < config.stepTicks) return;
            double days = Math.min((now - lastStepTick) / 24000.0, 1.0);   // cap catch-up after lag/pause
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
