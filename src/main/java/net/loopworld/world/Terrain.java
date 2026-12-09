package net.loopworld.world;

/**
 * Continentality -> surface height. Deep oceans: shelf, slope, abyssal plain, trenches.
 * Heights are Minecraft block Y; sea level 63, world floor -64.
 */
public final class Terrain {
    public static final int SEA_LEVEL = 63;
    public static final int ABYSS_Y = -40;      // typical deep-ocean floor (~100 blocks of water)
    public static final int TRENCH_Y = -58;     // trench bottoms

    private final TorusNoise continents, detail, trenchNoise;

    public Terrain(long seed, int worldSize) {
        this.continents = new TorusNoise(seed, worldSize, 3);
        this.detail = new TorusNoise(seed ^ 0xA5A5A5L, worldSize, 16);
        this.trenchNoise = new TorusNoise(seed ^ 0x7777L, worldSize, 6);
    }

    /** ~[-1,1]: negative = ocean, positive = land. */
    public double continentality(double x, double z) { return continents.fbm(x, z, 5) * 1.6 + -0.25; }

    public int surfaceY(double x, double z) {
        double c = continentality(x, z);
        double d = detail.fbm(x, z, 4);
        if (c >= 0) {
            // land: gentle lowlands rising into mountains inland
            double inland = Math.min(1.0, c / 0.8);
            return (int) Math.round(SEA_LEVEL + 2 + inland * inland * 90 + d * 14 * inland);
        }
        double depth = -c;                                   // 0 at coast, grows offshore
        double shelf = Math.min(depth / 0.12, 1.0);          // shallow continental shelf
        double slope = smoothstep(0.12, 0.35, depth);        // steep drop-off
        double y = SEA_LEVEL - 2 - shelf * 14;               // shelf bottom around y 47
        y = y + (ABYSS_Y - y) * slope;                       // slope down to the abyssal plain
        y += d * 5 * (1 - slope * 0.7);                      // seafloor relief
        double trench = ridge(trenchNoise.fbm(x, z, 3)) * smoothstep(0.35, 0.55, depth);
        y -= trench * (ABYSS_Y - TRENCH_Y);                  // narrow trenches in the deepest areas
        return (int) Math.round(Math.max(y, -62));
    }

    private static double ridge(double n) { double r = 1 - Math.abs(n) * 6; return r > 0 ? r * r : 0; }
    private static double smoothstep(double a, double b, double v) {
        double t = Math.min(1, Math.max(0, (v - a) / (b - a))); return t * t * (3 - 2 * t);
    }
}
