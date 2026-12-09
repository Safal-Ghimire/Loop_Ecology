package net.loopworld.sim;

import java.util.*;

/** Weighted type pick for materialization spawns, biased by a cell's remembered pool composition. */
public final class SpawnBias {
    private SpawnBias() {}

    /**
     * Pick a registry id proportionally to {@code bias} restricted to {@code available} types
     * (ids from uninstalled mods are simply unavailable). Falls back to uniform when the cell
     * has no usable memory. Returns null only when {@code available} is empty.
     */
    public static String pick(Map<String, Double> bias, List<String> available, Random rng) {
        if (available.isEmpty()) return null;
        double sum = 0;
        for (String id : available) sum += weight(bias, id);
        if (sum <= 1e-9) return available.get(rng.nextInt(available.size()));
        double r = rng.nextDouble() * sum;
        for (String id : available) {
            r -= weight(bias, id);
            if (r <= 0) return id;
        }
        return available.get(available.size() - 1);
    }

    private static double weight(Map<String, Double> bias, String id) {
        Double w = bias == null ? null : bias.get(id);
        return w == null ? 0 : Math.max(0, w);
    }
}
