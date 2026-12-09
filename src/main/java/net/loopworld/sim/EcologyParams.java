package net.loopworld.sim;

/** Tunable constants. Rates are per in-game day; populations are animals per cell. */
public final class EcologyParams {
    public double vegGrowth = 0.10, vegSeeding = 0.0005, vegWinterLoss = 0.01;
    public double grazePerAnimal = 0.0012, halfSatVeg = 0.25;
    public double herbBirth = 0.07, herbDeath = 0.04, herbCrowding = 300;   // crowding scales with fertility
    public double killPerPred = 0.3, halfSatPrey = 8, maxPreyFractionPerDay = 0.03;
    public double predConversion = 0.1, predDeath = 0.02;
    public double herbMove = 0.05, predMove = 0.04, birdMove = 0.35;        // fraction leaving a cell per day
    public double birdIdealTemp = 15, birdTempRange = 20;
}
