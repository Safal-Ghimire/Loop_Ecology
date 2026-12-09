package net.loopworld.sim;

/** Periodic climate: warm "equator" at cell row 0, cold "poles" half a world away (torus-safe). */
public final class Climate {
    private Climate() {}

    /** @param cz cell row, @param n cells per side, @param phase year phase 0..1 (0 = northern spring equinox) */
    public static double temperature(int cz, int n, double phase) {
        double a = 2 * Math.PI * cz / n;
        double base = 10 + 20 * Math.cos(a);                       // 30C equator .. -10C pole
        double polar = (1 - Math.cos(a)) / 2;                      // 0 at equator, 1 at pole
        double hemi = Math.signum(Math.sin(a));                    // opposite seasons in the two halves
        double swing = 4 + 14 * polar;                             // bigger seasons toward the poles
        return base + hemi * swing * Math.sin(2 * Math.PI * phase);
    }

    /**
     * 0..1: how deep into the local warm half-year (spring + summer) this row is.
     * Ramps up through spring, peaks at the summer solstice, back to 0 at the autumn equinox.
     * The two hemispheres have opposite seasons; the equator row follows the global calendar
     * (its temperature barely swings anyway).
     */
    public static double breedingSeason(int cz, int n, double phase) {
        double hemi = Math.signum(Math.sin(2 * Math.PI * cz / n));
        double s = Math.sin(2 * Math.PI * phase);
        return Math.max(0, hemi == 0 ? s : hemi * s);
    }
}
