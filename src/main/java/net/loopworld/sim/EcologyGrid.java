package net.loopworld.sim;

import java.io.*;

/** Coarse, torus-wrapped ecology simulation: vegetation, herbivores, predators, migratory birds. */
public final class EcologyGrid {
    public final int n;              // cells per side
    public final int cellBlocks;     // blocks per cell side
    public final EcologyParams p;
    final double[] veg, fert;
    final double[][] pop = new double[Species.values().length][];
    final boolean[] frozen;          // cells whose animals are real entities right now

    public EcologyGrid(int n, int cellBlocks, long seed, EcologyParams p) {
        this.n = n; this.cellBlocks = cellBlocks; this.p = p;
        int c = n * n;
        veg = new double[c]; fert = new double[c]; frozen = new boolean[c];
        for (int i = 0; i < pop.length; i++) pop[i] = new double[c];
        java.util.Random r = new java.util.Random(seed);
        for (int i = 0; i < c; i++) {
            fert[i] = 0.25 + 0.75 * r.nextDouble();
            veg[i] = fert[i] * 0.6;
            pop[Species.HERBIVORE.ordinal()][i] = 40 * fert[i] * r.nextDouble();
            pop[Species.PREDATOR.ordinal()][i] = 1.5 * r.nextDouble();
            pop[Species.BIRD.ordinal()][i] = 20 * r.nextDouble();
        }
    }

    public int cell(int x, int z) { return Math.floorMod(z, n) * n + Math.floorMod(x, n); }
    public int cellOfBlock(double bx, double bz) {
        return cell(Math.floorDiv((int) Math.floor(bx), cellBlocks), Math.floorDiv((int) Math.floor(bz), cellBlocks));
    }
    public double get(Species s, int cell) { return pop[s.ordinal()][cell]; }
    public void set(Species s, int cell, double v) { pop[s.ordinal()][cell] = Math.max(0, v); }
    public double veg(int cell) { return veg[cell]; }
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
        double[] comfort = new double[n * n];
        for (int z = 0; z < n; z++) {
            for (int x = 0; x < n; x++) {
                int i = z * n + x;
                double t = Climate.temperature(z, n, phase);
                double warm = clamp((t - 2) / 18, 0, 1);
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
            }
        }
        // Migration. Herbivores follow food, predators follow herbivores, birds follow comfortable climate + food.
        double[] herbAttr = new double[n * n], birdAttr = new double[n * n];
        for (int i = 0; i < n * n; i++) { herbAttr[i] = veg[i]; birdAttr[i] = comfort[i] * comfort[i] * (0.3 + veg[i]); }
        migrate(H, herbAttr, p.herbMove, dt);
        migrate(P, H, p.predMove, dt);
        migrate(B, birdAttr, p.birdMove, dt);
    }

    /** Conserving flow to the 4 neighbours, weighted by attractiveness; frozen cells neither send nor receive. */
    private void migrate(double[] pop, double[] attract, double rate, double dt) {
        double[] delta = new double[pop.length];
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
                delta[k] += f; delta[i] -= f;
            }
        }
        for (int i = 0; i < pop.length; i++) pop[i] = Math.max(0, pop[i] + delta[i]);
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
