package net.loopworld.sim;

public final class SeasonClock {
    private final double yearDays;
    public SeasonClock(double yearDays) { this.yearDays = yearDays; }

    public double yearPhase(long gameTicks) {
        double days = gameTicks / 24000.0;
        return (days % yearDays) / yearDays;
    }
    public static String name(double phase) {
        return new String[]{"spring", "summer", "autumn", "winter"}[(int) (phase * 4) & 3];
    }
}
