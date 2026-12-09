package net.loopworld;

import net.loopworld.sim.EcologyGrid;
import net.loopworld.sim.Materializer;
import net.loopworld.sim.SpawnBias;
import net.loopworld.sim.Species;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * Real-entity bridge for the Materializer. Species -> entity types come from loopworld.properties
 * (herbivoreEntityIds / predatorEntityIds / birdEntityIds), so mod animals (Naturalist, Realistic
 * Wildlife, ...) can be mapped without code changes. Spawns are biased by the cell's remembered
 * pool composition (SpawnBias), so a hunted sheep pasture comes back as sheep, not random cows.
 *
 * Not compiled against Minecraft in the sandbox. Lines marked VERIFY may need renaming in 26.3.
 */
public final class EntityAdapter implements Materializer.Adapter {
    private static final System.Logger LOG = System.getLogger("loopworld");

    private final ServerLevel level;
    private final EcologyGrid grid;
    private final RandomSource rng;
    private final Map<EntityType<?>, Species> mapping = new HashMap<>();
    private final Map<String, EntityType<?>> typesById = new HashMap<>();
    private final Map<Species, List<String>> idsBySpecies = new EnumMap<>(Species.class);

    public EntityAdapter(ServerLevel level, EcologyGrid grid, LoopConfig config) {
        this.level = level;
        this.grid = grid;
        this.rng = level.getRandom();                       // VERIFY in 26.3 (was getRandom)
        for (Species s : Species.values()) idsBySpecies.put(s, new ArrayList<>());
        map(config.herbivoreEntityIds, Species.HERBIVORE);
        map(config.predatorEntityIds, Species.PREDATOR);
        map(config.birdEntityIds, Species.BIRD);
    }

    private void map(String ids, Species s) {
        for (String id : LoopConfig.idList(ids)) {
            EntityType<?> t = resolve(id);
            if (t != null) {
                mapping.put(t, s);
                typesById.put(id, t);
                idsBySpecies.get(s).add(id);
            }
        }
    }

    /** Registry lookup; warns and returns null for ids from mods that are not installed. */
    public static EntityType<?> resolve(String id) {
        // VERIFY in 26.3: registry lookup (was BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(id)))
        Optional<EntityType<?>> t = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(id));
        if (t.isEmpty()) LOG.log(System.Logger.Level.WARNING, "Unknown entity id '" + id + "' (mod not installed?), skipping");
        return t.orElse(null);
    }

    /** Registry id string for an entity type (used to record which type died). */
    public static String idOf(EntityType<?> t) {
        // VERIFY in 26.3: registry key (was BuiltInRegistries.ENTITY_TYPE.getKey(t))
        return BuiltInRegistries.ENTITY_TYPE.getKey(t).toString();
    }

    /** Which grid species this entity type belongs to, or null if unmapped. Used by the death hook too. */
    public Species speciesOf(EntityType<?> t) { return mapping.get(t); }

    /** Player-owned / special animals never count toward the wild grid and are never despawned. */
    public static boolean owned(Entity e) {
        if (e.hasCustomName()) return true;                              // VERIFY in 26.3 (was hasCustomName)
        if (e instanceof TamableAnimal t && t.isTame()) return true;     // VERIFY in 26.3 (was isTame)
        if (e instanceof Mob m && (m.isPersistenceRequired() || m.isLeashed())) return true; // VERIFY in 26.3
        return false;
    }

    private AABB box(int cell) {
        int cx = cell % grid.n, cz = cell / grid.n;
        int x0 = cx * grid.cellBlocks, z0 = cz * grid.cellBlocks;
        // VERIFY in 26.3: build height accessors (were getMinBuildHeight / getMaxBuildHeight)
        return new AABB(x0, level.getMinBuildHeight(), z0,
                x0 + grid.cellBlocks, level.getMaxBuildHeight(), z0 + grid.cellBlocks);
    }

    private List<Entity> wild(int cell, Species s) {
        // VERIFY in 26.3: entity query (was level.getEntities((Entity) null, box, predicate))
        return level.getEntities((Entity) null, box(cell),
                e -> e.isAlive() && mapping.get(e.getType()) == s && !owned(e));
    }

    @Override
    public int live(int cell, Species s) { return wild(cell, s).size(); }

    @Override
    public Map<String, Integer> liveByType(int cell, Species s) {
        Map<String, Integer> counts = new HashMap<>();
        for (Entity e : wild(cell, s)) counts.merge(idOf(e.getType()), 1, Integer::sum);
        return counts;
    }

    @Override
    public void spawn(int cell, Species s, int count, Map<String, Double> bias) {
        List<String> ids = idsBySpecies.get(s);
        if (ids.isEmpty()) return;
        int cx = cell % grid.n, cz = cell / grid.n;
        Random javaRng = new Random(rng.nextLong());        // VERIFY in 26.3 (RandomSource.nextLong)
        for (int i = 0; i < count; i++) {
            String id = SpawnBias.pick(bias, ids, javaRng); // remembered composition biases the type pick
            EntityType<?> t = typesById.get(id);
            if (t == null) continue;
            for (int attempt = 0; attempt < 8; attempt++) {
                int x = cx * grid.cellBlocks + rng.nextInt(grid.cellBlocks);
                int z = cz * grid.cellBlocks + rng.nextInt(grid.cellBlocks);
                // VERIFY in 26.3: surface height (was getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z))
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos ground = BlockPos.containing(x, y, z);        // VERIFY in 26.3 (was BlockPos.containing)
                if (level.getBlockState(ground.below()).liquid()) continue;   // VERIFY in 26.3 (was isLiquid / liquid())
                // birds arrive in the air, land animals on the ground
                int yy = s == Species.BIRD ? y + 2 + rng.nextInt(4) : y;
                // VERIFY in 26.3: spawn (was EntityType.spawn(ServerLevel, BlockPos, MobSpawnType))
                Entity e = t.spawn(level, BlockPos.containing(x, yy, z), MobSpawnType.NATURAL);
                if (e != null) break;
            }
        }
    }

    @Override
    public void despawn(int cell, Species s, int count) {
        List<Entity> es = wild(cell, s);
        for (int i = 0; i < Math.min(count, es.size()); i++) es.get(i).discard();   // VERIFY in 26.3 (was discard)
    }
}
