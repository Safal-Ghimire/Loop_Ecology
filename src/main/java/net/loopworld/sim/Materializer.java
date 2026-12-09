package net.loopworld.sim;

import java.util.*;

/**
 * Bridge between the abstract grid and real entities.
 * Near players a cell is "active": it is filled with real entities, and the grid number just mirrors the live count
 * (so nothing is created or lost). When the player leaves, the live count is written back and entities are removed.
 * Activate radius < deactivate radius (margin) gives hysteresis so cells don't flicker.
 * Spawns are biased by the cell's remembered composition, so a hunted sheep pasture comes back as sheep.
 */
public final class Materializer {
    public interface Adapter {
        int live(int cell, Species s);
        /** Live counts per entity registry id, for composition mirroring. Null = not supported. */
        default Map<String, Integer> liveByType(int cell, Species s) { return null; }
        /** Spawn count animals; bias maps registry id -> remembered fraction of the pool (may be empty). */
        void spawn(int cell, Species s, int count, Map<String, Double> bias);
        void despawn(int cell, Species s, int count);
    }

    private final Set<Integer> active = new HashSet<>();
    private final Random rng;
    public Materializer(long seed) { rng = new Random(seed); }
    public int activeCount() { return active.size(); }

    public void sync(EcologyGrid g, int[] playerCells, int activateR, int margin, Adapter a) {
        int n = g.n, reach = activateR + margin;
        Set<Integer> next = new HashSet<>();
        for (int pc : playerCells) {
            int px = pc % n, pz = pc / n;
            for (int dz = -reach; dz <= reach; dz++) for (int dx = -reach; dx <= reach; dx++) {
                int c = g.cell(px + dx, pz + dz), d = Math.max(Math.abs(dx), Math.abs(dz));
                if (d <= activateR || (d <= reach && active.contains(c))) next.add(c);
            }
        }
        for (int c : next) {
            if (!active.contains(c)) {                         // activate: spawn to match the grid
                g.setFrozen(c, true);
                for (Species s : Species.values()) {
                    int target = stochasticRound(g.get(s, c));
                    int delta = target - a.live(c, s);
                    if (delta > 0) a.spawn(c, s, delta, g.composition(s, c));
                }
            }
            for (Species s : Species.values()) {               // live count is the truth
                g.set(s, c, a.live(c, s));
                g.setLiveComposition(s, c, a.liveByType(c, s));
            }
        }
        for (int c : new ArrayList<>(active)) {
            if (!next.contains(c)) {                           // deactivate: write back, remove entities
                for (Species s : Species.values()) {
                    int live = a.live(c, s);
                    g.set(s, c, live);
                    g.setLiveComposition(s, c, a.liveByType(c, s));
                    if (live > 0) a.despawn(c, s, live);
                }
                g.setFrozen(c, false);
            }
        }
        active.clear(); active.addAll(next);
    }

    private int stochasticRound(double v) { int f = (int) Math.floor(v); return f + (rng.nextDouble() < v - f ? 1 : 0); }
}
