package net.loopworld.sim;

import java.io.*;
import java.util.Arrays;

/** Coarse, torus-wrapped ecology simulation: vegetation, herbivores, predators, migratory birds. */
public final class EcologyGrid {
    public final int n;              // cells per side
    public final int cellBlocks;     // blocks per cell side
    public final EcologyParams p;
    final double[] veg, fert;
    final double[][] pop = new double[Species.values().length][];
    final boolean[] frozen;          // cells whose animals are real entities right now
    // Scratch buffers reused every sub-step (worlds can be 20k+ blocks a side; no per-step GC churn).
    private final double[] comfort, herbAttr, birdAttr, flow;

    public EcologyGrid(int n, int cellBlocks, long seed, EcologyParams p) {
        this.n = n; this.cellBlocks = cellBlocks; this.p = p;
        int c = n * n;
        veg = new double[c]; fert = new double[c]; frozen = new boolean[c];
        comfort = new double[c]; herbAttr = new double[c]; birdAttr = new double[c]; flow = new double[c];
        for (int i = 0; i < pop.length; i++) pop[i] = new double[c];
        java.util.Random r = new java.util.Random(seed);
        for (int i = 0; i < c; i++) {
            fert[i] = 0.25 + 0.75 * r.nextDouble();
            veg[i] = fert[i] * 0.6;
            pop[Species.HERBIVORE.ordinal()][i] = 40 * fert[i] * r.nextDouble();
            pop[Species.PREDATOR.ordinal()][i] = 1.5 * r.nextDouble();
            pop[Species.BIRD.ordinal()][i] = Math.min(20 * r.nextDouble(), p.birdCapacity * fert[i]);
        }
    }

    public int cell(int x, int z) { return Math.floorMod(z, n) * n + Math.floorMod(x, n); }
    public int cellOfBlock(double bx, double bz) {
        return cell(Math.floorDiv((int) Math.floor(bx), cellBlocks), Math.floorDiv((int) Math.floor(bz), cellBlocks));
    }
    public double get(Species s, int cell) { return pop[s.ordinal()][cell]; }
    public void set(Species s, int cell, double v) { pop[s.ordinal()][cell] = Math.max(0, v); }
    public double veg(int cell) { return veg[cell]; }
    public double fertility(int cell) { return fert[cell]; }
    /** Carrying capacity for birds in this cell (scales with soil fertility). */
    public double birdCapacity(int cell) { return p.birdCapacity * fert[cell]; }
    public boolean frozen(int cell) { return frozen[cell]; }
    public void setFrozen(int cell, boolean f) { frozen[cell] = f; }
    public double total(Species s) { double t = 0; for (double v : pop[s.ordinal()]) t += v; return t; }

    /** Advance by dtDays (sub-stepped for stability). */
    public void step(double dtDays, double yearPhase) {
        int sub = (int) Math.ceil(dtDays / 0.25);
        double dt = dtDays / sub;
        for (int s = 0; s < sub; s++) stepOnce(dt, yearPhase);
    }

    private void stepOnce(double dt, double phase) {
        double[] H = pop[Species.HERBIVORE.ordinal()], P = pop[Species.PREDATOR.ordinal()], B = pop[Species.BIRD.ordinal()];
        for (int z = 0; z < n; z++) {
            double t = Climate.temperature(z, n, phase);
            double warm = clamp((t - 2) / 18, 0, 1);
            double season = Climate.breedingSeason(z, n, phase);   // local spring/summer intensity, 0..1
            double cold = clamp(-t / 10, 0, 1);                    // 0 above freezing, 1 at -10C and below
            for (int x = 0; x < n; x++) {
                int i = z * n + x;
                comfort[i] = clamp(1 - Math.abs(t - p.birdIdealTemp) / p.birdTempRange, 0, 1);

                double v = veg[i];
                double grazed = 0;
                if (!frozen[i]) grazed = Math.min(v * 0.5, H[i] * p.grazePerAnimal * v / (v + p.halfSatVeg) * dt);
                v += (p.vegGrowth * warm * v * (1 - v / fert[i]) + p.vegSeeding * fert[i] * warm
                      - (t < 0 ? p.vegWinterLoss * v : 0)) * dt - grazed;
                veg[i] = clamp(v, 0, fert[i]);

                if (frozen[i]) continue;                 // real entities rule here
                double foodSat = veg[i] / (veg[i] + p.halfSatVeg);
                double preySat = H[i] / (H[i] + p.halfSatPrey);
                double kills = Math.min(P[i] * p.killPerPred * preySat * dt, H[i] * p.maxPreyFractionPerDay * dt);
                double crowd = 1 + H[i] / (p.herbCrowding * fert[i]);
                H[i] = Math.max(0, H[i] + H[i] * (p.herbBirth * foodSat - p.herbDeath * crowd) * dt - kills);
                P[i] = Math.max(0, P[i] + kills * p.predConversion - P[i] * p.predDeath * dt);   // well-fed packs breed, hungry ones fade

                // Birds: logistic breeding gated by local spring/summer, comfortable temperature and food,
                // capped at the cell's carrying capacity K. Deaths run year-round (crowding + cold).
                // After a hunt the cell regrows over seasons; neighbours also trickle birds in (migrate below).
                double K = Math.max(1e-6, p.birdCapacity * fert[i]);
                double breed = p.birdBirth * season * comfort[i] * foodSat;
                double birdCrowd = 1 + B[i] / K;
                B[i] = Math.max(0, B[i] + (B[i] * breed * (1 - B[i] / K)
                                           - B[i] * (p.birdDeath * birdCrowd + p.birdColdDeath * cold)) * dt);
            }
        }
        // Migration. Herbivores follow food, predators follow herbivores, birds follow comfortable climate + food.
        for (int i = 0; i < n * n; i++) { herbAttr[i] = veg[i]; birdAttr[i] = comfort[i] * comfort[i] * (0.3 + veg[i]); }
        migrate(H, herbAttr, p.herbMove, dt);
        migrate(P, H, p.predMove, dt);
        migrate(B, birdAttr, p.birdMove, dt);
    }

    /** Conserving flow to the 4 neighbours, weighted by attractiveness; frozen cells neither send nor receive. */
    private void migrate(double[] pop, double[] attract, double rate, double dt) {
        Arrays.fill(flow, 0);
        int[] nb = new int[4];
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int i = z * n + x;
            if (frozen[i] || pop[i] <= 0) continue;
            nb[0] = cell(x + 1, z); nb[1] = cell(x - 1, z); nb[2] = cell(x, z + 1); nb[3] = cell(x, z - 1);
            double sum = 0;
            for (int k : nb) if (!frozen[k]) sum += attract[k] + 1e-6;
            if (sum <= 0) continue;
            double move = pop[i] * Math.min(1, rate * dt);
            for (int k : nb) if (!frozen[k]) {
                double f = move * (attract[k] + 1e-6) / sum;
                flow[k] += f; flow[i] -= f;
            }
        }
        for (int i = 0; i < pop.length; i++) pop[i] = Math.max(0, pop[i] + flow[i]);
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    // ---- persistence ----
    public void write(DataOutputStream out) throws IOException {
        out.writeInt(n); out.writeInt(cellBlocks);
        for (int i = 0; i < n * n; i++) {
            out.writeDouble(veg[i]); out.writeDouble(fert[i]);
            for (double[] a : pop) out.writeDouble(a[i]);
        }
    }
    public void read(DataInputStream in) throws IOException {
        if (in.readInt() != n || in.readInt() != cellBlocks) throw new IOException("grid size mismatch");
        for (int i = 0; i < n * n; i++) {
            veg[i] = in.readDouble(); fert[i] = in.readDouble();
            for (double[] a : pop) a[i] = in.readDouble();
        }
    }
}
