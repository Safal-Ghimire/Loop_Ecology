package net.loopworld.sim;

/** Tunable constants. Rates are per in-game day; populations are animals per cell. */
public final class EcologyParams {
    public double vegGrowth = 0.10, vegSeeding = 0.0005, vegWinterLoss = 0.01;
    public double grazePerAnimal = 0.0012, halfSatVeg = 0.25;
    public double herbBirth = 0.07, herbDeath = 0.04, herbCrowding = 300;   // crowding scales with fertility
    public double killPerPred = 0.3, halfSatPrey = 8, maxPreyFractionPerDay = 0.03;
    public double predConversion = 0.1, predDeath = 0.02;
    public double herbMove = 0.05, predMove = 0.04, birdMove = 0.25;        // fraction leaving a cell per day

    // Birds: seasonal breeders. They raise young in local spring/summer when it is comfortable
    // and vegetation is good, up to a per-cell carrying capacity; the rest of the year they
    // only die (old age, crowding, cold) and migrate. Hunting a cell therefore dents it for
    // seasons, and an emptied cell refills gradually from neighbours rather than instantly.
    public double birdIdealTemp = 15, birdTempRange = 20;
    public double birdBirth = 0.25;        // max per-capita births/day at peak season, full comfort and food (a clutch over a month)
    public double birdDeath = 0.012;       // baseline per-capita deaths/day (scaled up by crowding)
    public double birdColdDeath = 0.035;   // extra per-capita deaths/day at -10C and below
    public double birdCapacity = 24;       // birds per cell at fertility 1.0 (K = birdCapacity * fertility)
}
