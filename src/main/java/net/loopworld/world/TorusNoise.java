package net.loopworld.world;

/**
 * Seamlessly periodic fractal value noise. The lattice wraps, so
 * noise(x, z) == noise(x + period, z) == noise(x, z + period) exactly.
 */
public final class TorusNoise {
    private final long seed;
    private final double period;     // world size in blocks
    private final int baseCells;     // lattice cells across the world at octave 0

    public TorusNoise(long seed, int worldSizeBlocks, int baseCells) {
        this.seed = seed;
        this.period = worldSizeBlocks;
        this.baseCells = baseCells;
    }

    private static double smooth(double t) { return t * t * t * (t * (t * 6 - 15) + 10); }

    private double lattice(int ix, int iz, int cells, int octave) {
        long h = seed + octave * 0x9E3779B97F4A7C15L;
        h ^= (long) Math.floorMod(ix, cells) * 0xBF58476D1CE4E5B9L;
        h ^= (long) Math.floorMod(iz, cells) * 0x94D049BB133111EBL;
        h ^= h >>> 30; h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27; h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return ((h >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
    }

    public double octave(double x, double z, int octave) {
        int cells = baseCells << octave;
        double fx = x / period * cells, fz = z / period * cells;
        int ix = (int) Math.floor(fx), iz = (int) Math.floor(fz);
        double tx = smooth(fx - ix), tz = smooth(fz - iz);
        double a = lattice(ix, iz, cells, octave), b = lattice(ix + 1, iz, cells, octave);
        double c = lattice(ix, iz + 1, cells, octave), d = lattice(ix + 1, iz + 1, cells, octave);
        return (a + (b - a) * tx) + ((c + (d - c) * tx) - (a + (b - a) * tx)) * tz;
    }

    /** Fractal sum, roughly in [-1, 1]. */
    public double fbm(double x, double z, int octaves) {
        double sum = 0, amp = 1, norm = 0;
        for (int o = 0; o < octaves; o++) { sum += octave(x, z, o) * amp; norm += amp; amp *= 0.5; }
        return sum / norm;
    }
}
