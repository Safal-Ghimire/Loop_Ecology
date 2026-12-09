package net.loopworld.sim;

import java.io.*;
import java.util.*;

/** Coarse, torus-wrapped ecology simulation: vegetation, herbivores, predators, migratory birds. */
public final class EcologyGrid {
    private static final int MAGIC = 0x4C574532;   // "LWE2" save format: variants + composition memory

    public final int n;              // cells per side
    public final int cellBlocks;     // blocks per cell side
    public final EcologyParams p;
    final double[] veg, fert;
    final double[][] pop = new double[Species.values().length][];
    final boolean[] frozen;          // cells whose animals are real entities right now

    // Per-cell composition memory: which entity types make up each pool, as fractions summing to 1.
    // Deaths remove the dead type's share; a wiped-out cell KEEPS its last fractions, so respawns
    // are biased toward what lived there before. Migration mixes fractions; births keep them.
    private final String[][] variants;   // [species][index] = registry id
    private final double[][] comp;       // [species][cell * V + v]; null when the species has no variants

    // Scratch buffers reused every sub-step (worlds can be 20k+ blocks a side; no per-step GC churn).
    private final double[] comfort, herbAttr, birdAttr, flow, compFlow, inflow;

    public EcologyGrid(int n, int cellBlocks, long seed, EcologyParams p) { this(n, cellBlocks, seed, p, null); }

    public EcologyGrid(int n, int cellBlocks, long seed, EcologyParams p, Map<Species, List<String>> variants) {
        this.n = n; this.cellBlocks = cellBlocks; this.p = p;
        int c = n * n, S = Species.values().length;
        veg = new double[c]; fert = new double[c]; frozen = new boolean[c];
        comfort = new double[c]; herbAttr = new double[c]; birdAttr = new double[c]; flow = new double[c];
        inflow = new double[c];
        for (int i = 0; i < pop.length; i++) pop[i] = new double[c];

        this.variants = new String[S][];
        comp = new double[S][];
        int maxV = 1;
        for (Species s : Species.values()) {
            List<String> vs = variants == null ? null : variants.get(s);
            this.variants[s.ordinal()] = vs == null ? new String[0] : vs.toArray(new String[0]);
            int V = this.variants[s.ordinal()].length;
            maxV = Math.max(maxV, V);
            if (V > 0) {
                comp[s.ordinal()] = new double[c * V];
                for (int i = 0; i < c * V; i++) comp[s.ordinal()][i] = 1.0 / V;   // uniform prior: no bias yet
            }
        }
        compFlow = new double[c * maxV];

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

    // ---- composition memory ----

    public int variantIndex(Species s, String id) {
        String[] vs = variants[s.ordinal()];
        for (int v = 0; v < vs.length; v++) if (vs[v].equals(id)) return v;
        return -1;
    }

    /** Snapshot of a cell's pool composition (fractions over registry ids). Empty when no variants configured. */
    public Map<String, Double> composition(Species s, int cell) {
        Map<String, Double> m = new LinkedHashMap<>();
        double[] cs = comp[s.ordinal()];
        if (cs == null) return m;
        int V = variants[s.ordinal()].length, base = cell * V;
        for (int v = 0; v < V; v++) if (cs[base + v] > 1e-6) m.put(variants[s.ordinal()][v], cs[base + v]);
        return m;
    }

    /** A wild animal of this type died here: decrement the pool and remove that type's share. */
    public void recordDeath(Species s, int cell, String id) {
        double before = get(s, cell);
        set(s, cell, before - 1);
        double[] cs = comp[s.ordinal()];
        if (cs == null) return;
        int V = variants[s.ordinal()].length, v = variantIndex(s, id);
        if (v < 0 || before <= 1 + 1e-9) return;   // pool emptied (or fractional): keep fractions as memory
        int base = cell * V;
        double sum = 0;
        for (int u = 0; u < V; u++) {
            double w = Math.max(0, cs[base + u] * before - (u == v ? 1 : 0));
            cs[base + u] = w; sum += w;
        }
        if (sum > 0) for (int u = 0; u < V; u++) cs[base + u] /= sum;
    }

    /** Mirror observed live entities into the composition. Zero live keeps the previous memory. */
    public void setLiveComposition(Species s, int cell, Map<String, Integer> liveByType) {
        double[] cs = comp[s.ordinal()];
        if (cs == null || liveByType == null) return;
        int V = variants[s.ordinal()].length, base = cell * V;
        double[] w = new double[V];
        double total = 0;
        for (Map.Entry<String, Integer> e : liveByType.entrySet()) {
            int v = variantIndex(s, e.getKey());
            if (v >= 0 && e.getValue() > 0) { w[v] = e.getValue(); total += e.getValue(); }
        }
        if (total <= 0) return;                    // wiped out: remember what was here
        for (int v = 0; v < V; v++) cs[base + v] = w[v] / total;
    }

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
        migrate(H, herbAttr, p.herbMove, dt, comp[Species.HERBIVORE.ordinal()], variants[Species.HERBIVORE.ordinal()].length);
        migrate(P, H, p.predMove, dt, comp[Species.PREDATOR.ordinal()], variants[Species.PREDATOR.ordinal()].length);
        migrate(B, birdAttr, p.birdMove, dt, comp[Species.BIRD.ordinal()], variants[Species.BIRD.ordinal()].length);
    }

    /**
     * Conserving flow to the 4 neighbours, weighted by attractiveness; frozen cells neither send nor receive.
     * Migrants carry their home composition with them, so destination fractions become a weighted mix.
     */
    private void migrate(double[] pop, double[] attract, double rate, double dt, double[] cs, int V) {
        Arrays.fill(flow, 0);
        boolean mix = cs != null && V > 0;
        int c = n * n;
        if (mix) { Arrays.fill(compFlow, 0, c * V, 0); Arrays.fill(inflow, 0); }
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
                if (mix && f > 0) {
                    inflow[k] += f;
                    int bk = k * V, bi = i * V;
                    for (int v = 0; v < V; v++) compFlow[bk + v] += f * cs[bi + v];
                }
            }
        }
        if (mix) {   // mix incoming compositions into destinations (outflow leaves fractions unchanged)
            for (int k = 0; k < c; k++) {
                if (inflow[k] <= 0) continue;
                int bk = k * V;
                double sum = 0;
                for (int v = 0; v < V; v++) { double w = cs[bk + v] * pop[k] + compFlow[bk + v]; cs[bk + v] = w; sum += w; }
                if (sum > 0) for (int v = 0; v < V; v++) cs[bk + v] /= sum;
            }
        }
        for (int i = 0; i < c; i++) pop[i] = Math.max(0, pop[i] + flow[i]);
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    // ---- persistence (format LWE2: variants + composition; older saves are rejected and start fresh) ----
    public void write(DataOutputStream out) throws IOException {
        out.writeInt(MAGIC); out.writeInt(n); out.writeInt(cellBlocks);
        for (int s = 0; s < variants.length; s++) {
            out.writeInt(variants[s].length);
            for (String id : variants[s]) out.writeUTF(id);
        }
        for (int i = 0; i < n * n; i++) {
            out.writeDouble(veg[i]); out.writeDouble(fert[i]);
            for (double[] a : pop) out.writeDouble(a[i]);
            for (int s = 0; s < comp.length; s++) {
                double[] cs = comp[s];
                if (cs == null) continue;
                int V = variants[s].length, base = i * V;
                for (int v = 0; v < V; v++) out.writeDouble(cs[base + v]);
            }
        }
    }

    public void read(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("unsupported ecology save format");
        if (in.readInt() != n || in.readInt() != cellBlocks) throw new IOException("grid size mismatch");
        Species[] species = Species.values();
        int[][] remap = new int[species.length][];   // saved variant index -> current index (-1 = dropped from config)
        int maxOldV = 1;
        for (int s = 0; s < species.length; s++) {
            int oldV = in.readInt();
            remap[s] = new int[oldV];
            for (int o = 0; o < oldV; o++) remap[s][o] = variantIndex(species[s], in.readUTF());
            maxOldV = Math.max(maxOldV, oldV);
        }
        double[] tmp = new double[maxOldV];
        for (int i = 0; i < n * n; i++) {
            veg[i] = in.readDouble(); fert[i] = in.readDouble();
            for (double[] a : pop) a[i] = in.readDouble();
            for (int s = 0; s < species.length; s++) {
                int oldV = remap[s].length;
                for (int o = 0; o < oldV; o++) tmp[o] = in.readDouble();
                double[] cs = comp[s];
                if (cs == null) continue;
                int V = variants[s].length, base = i * V;
                double sum = 0;
                for (int v = 0; v < V; v++) cs[base + v] = 0;
                for (int o = 0; o < oldV; o++) {
                    int v = remap[s][o];
                    if (v >= 0) { cs[base + v] += tmp[o]; sum += tmp[o]; }
                }
                if (sum > 1e-9) { for (int v = 0; v < V; v++) cs[base + v] /= sum; }
                else { for (int v = 0; v < V; v++) cs[base + v] = 1.0 / V; }   // nothing known: uniform prior
            }
        }
    }
}
