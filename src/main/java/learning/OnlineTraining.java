package learning;

import java.io.*;
import java.util.*;

/**
 * V14 learning rule. After every real move, the value of that move is moved toward
 * (its points + the best value available on the next board), or toward its points when the game ends.
 * There is no replay buffer and no delayed copy. Each weight has its own temporal-coherence step size
 * |E| / A, where E sums its signed errors and A their absolute values (Jaskowski 2016): the step stays
 * large while errors agree and shrinks once they cancel, protecting settled knowledge.
 * The update is normalized by the squared size of the inputs, scaled by BETA.
 */
final class OnlineTraining {
    static final int VERSION = 1;
    static final double BETA = 1.0;
    private final AdditiveModel facts;
    private final RelationalModel patterns;
    private final PreviewModel preview;
    private final double[] factE, factA, previewE, previewA;
    private final Map<Long, double[]> patternEA = new HashMap<>();
    private final int[] index = new int[AdditiveModel.sparseCapacity()];
    private final double[] amount = new double[AdditiveModel.sparseCapacity()];
    private final double[] previewInput;
    private final BoardFacts.Cache factCache;
    private long updates;
    private double meanAbsoluteError;

    OnlineTraining(AdditiveModel facts, BoardFacts.Cache factCache, RelationalModel patterns, PreviewModel preview) {
        if (!patterns.lean()) throw new IllegalArgumentException("V14 uses the lean pattern vocabulary");
        this.facts = facts; this.factCache = factCache; this.patterns = patterns; this.preview = preview;
        factE = new double[AdditiveModel.parameters()]; factA = new double[AdditiveModel.parameters()];
        // New v14 runs have no preview (10 Dec 2026: no measurable loss without it). Saved v14 runs that have one keep it.
        int previewSize = preview == null ? 0 : PreviewModel.SIZE;
        previewE = new double[previewSize]; previewA = new double[previewSize]; previewInput = new double[previewSize];
    }
    long updates() { return updates; }
    double meanAbsoluteError() { return meanAbsoluteError; }
    private static double step(double e, double a) { return a == 0 ? 1 : Math.abs(e) / a; }

    /** delta = target - current prediction, in model units (points / SCORE_SCALE). */
    void update(byte[] cells, int action, double delta) {
        if (!Double.isFinite(delta)) throw new IllegalStateException("Non-finite learning error");
        int n = AdditiveModel.sparse(factCache.get(cells, action), index, amount);
        long[] keys = patterns.features(cells, action).keys;
        if (preview != null) { Arrays.fill(previewInput, 0); PreviewModel.accumulate(preview.features(cells, action), 1, previewInput); }
        Map<Long, Integer> counts = new HashMap<>();
        for (long key : keys) counts.merge(key, 1, Integer::sum);
        double norm = 0;
        for (int i = 0; i < n; i++) norm += amount[i] * amount[i];
        for (int c : counts.values()) norm += (double) c * c;
        for (double x : previewInput) norm += x * x;
        double rate = BETA / norm;
        double[] w = facts.weightArray();
        for (int i = 0; i < n; i++) if (amount[i] != 0) {
            int j = index[i]; double g = delta * amount[i];
            w[j] += rate * step(factE[j], factA[j]) * g; factE[j] += g; factA[j] += Math.abs(g);
        }
        for (var entry : counts.entrySet()) {
            double[] ea = patternEA.computeIfAbsent(entry.getKey(), k -> new double[2]); double g = delta * entry.getValue();
            patterns.addWeight(entry.getKey(), rate * step(ea[0], ea[1]) * g); ea[0] += g; ea[1] += Math.abs(g);
        }
        double[] p = preview == null ? null : preview.weightArray();
        for (int j = 0; j < previewInput.length; j++) if (previewInput[j] != 0) {
            double g = delta * previewInput[j];
            p[j] += rate * step(previewE[j], previewA[j]) * g; previewE[j] += g; previewA[j] += Math.abs(g);
        }
        updates++;
        meanAbsoluteError = updates == 1 ? Math.abs(delta) : meanAbsoluteError * .999 + Math.abs(delta) * .001;
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(VERSION); out.writeLong(updates); out.writeDouble(meanAbsoluteError);
        for (int i = 0; i < factE.length; i++) { out.writeDouble(factE[i]); out.writeDouble(factA[i]); }
        for (int i = 0; i < previewE.length; i++) { out.writeDouble(previewE[i]); out.writeDouble(previewA[i]); }
        out.writeInt(patternEA.size());
        long[] keys = patternEA.keySet().stream().mapToLong(Long::longValue).sorted().toArray(); // stable byte layout
        for (long key : keys) { double[] ea = patternEA.get(key); out.writeLong(key); out.writeDouble(ea[0]); out.writeDouble(ea[1]); }
    }
    void read(DataInputStream in) throws IOException {
        if (in.readInt() != VERSION) throw new IOException("Unsupported v14 learning state");
        updates = in.readLong(); meanAbsoluteError = in.readDouble();
        if (updates < 0 || !Double.isFinite(meanAbsoluteError) || meanAbsoluteError < 0) throw new IOException("Invalid v14 learning state");
        for (int i = 0; i < factE.length; i++) { factE[i] = finite(in.readDouble()); factA[i] = nonNegative(in.readDouble()); }
        for (int i = 0; i < previewE.length; i++) { previewE[i] = finite(in.readDouble()); previewA[i] = nonNegative(in.readDouble()); }
        int count = in.readInt(); if (count < 0) throw new IOException("Invalid v14 pattern state");
        for (int i = 0; i < count; i++) patternEA.put(in.readLong(), new double[]{finite(in.readDouble()), nonNegative(in.readDouble())});
    }
    private static double finite(double x) throws IOException { if (!Double.isFinite(x)) throw new IOException("Invalid v14 step-size state"); return x; }
    private static double nonNegative(double x) throws IOException { if (!Double.isFinite(x) || x < 0) throw new IOException("Invalid v14 step-size state"); return x; }
}
