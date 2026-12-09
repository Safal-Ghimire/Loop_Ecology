package net.loopworld.sim;

/**
 * Read-only bridge for other mods / mixins (e.g. a ported Bird Life, a spawn filter, a map overlay).
 * Everything is in block coordinates and wraps with the world.
 */
public final class EcologyApi {
    private static volatile EcologyGrid grid;
    private static volatile double phase;

    private EcologyApi() {}
    public static void bind(EcologyGrid g) { grid = g; }
    public static void setYearPhase(double ph) { phase = ph; }

    public static boolean ready() { return grid != null; }
    public static double yearPhase() { return phase; }
    public static String season() { return SeasonClock.name(phase); }
    public static double density(Species s, double bx, double bz) {
        EcologyGrid g = grid; return g == null ? 0 : g.get(s, g.cellOfBlock(bx, bz));
    }
    public static double vegetation(double bx, double bz) {
        EcologyGrid g = grid; return g == null ? 0 : g.veg(g.cellOfBlock(bx, bz));
    }
    public static double temperatureC(double bz) {
        EcologyGrid g = grid; if (g == null) return 15;
        return Climate.temperature(Math.floorMod(Math.floorDiv((int) Math.floor(bz), g.cellBlocks), g.n), g.n, phase);
    }
}
