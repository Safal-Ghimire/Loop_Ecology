package net.loopworld;

import net.loopworld.sim.Materializer;
import net.loopworld.sim.Species;

/**
 * TODO (needs the Minecraft API, so it could not be compiled in the sandbox):
 *  live(cell, species)   -> count entities of the mapped types inside the cell's block box (ServerLevel entity query)
 *  spawn(cell, species)  -> spawn n entities at random valid surface spots inside the cell (EntityType.spawn)
 *  despawn(cell, species)-> discard n of them (skip named / tamed / leashed / player-owned animals)
 * Suggested mapping: HERBIVORE = sheep/cow/deer-like, PREDATOR = wolves, BIRD = a bird mod's entities.
 * Until this exists, keep materializeEntities=false: the grid still runs and is queryable via EcologyApi.
 */
public final class EntityAdapter implements Materializer.Adapter {
    @Override public int live(int cell, Species s) { return 0; }
    @Override public void spawn(int cell, Species s, int count) { }
    @Override public void despawn(int cell, Species s, int count) { }
}
