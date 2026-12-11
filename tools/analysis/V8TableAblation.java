package analysis;

import game.RandomSource;
import learning.Learner;
import training.*;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/**
 * Frozen ablation of a v8-family checkpoint: 4 arms x 200 fresh seeds, no training, no checkpoint writes.
 * Arm "unchanged"; arm "no-patterns" removes RelationalModel families 6/7/8 (exact-value lines,
 * relative lines, 2x2 squares); arm "no-movement" removes families 4/5 (tile motion, neighbour changes).
 * Arm "patterns-only" keeps families 6/7/8 and also zeroes the named board-fact curves (AdditiveModel) and preview weights.
 * A removed sparse entry predicts 0, i.e. exactly what an untrained entry would contribute.
 * Usage: java -cp target/classes:target/analysis analysis.V8TableAblation model.model newOutputDir
 */
public final class V8TableAblation {
    private static final long SEED = 202612081946L;
    private static final int COUNT = 200;
    private static final String[] ARMS = {"unchanged", "no-patterns", "no-movement", "patterns-only"};
    private static final int[][] REMOVE = {{}, {6, 7, 8}, {4, 5}, {1, 2, 3, 4, 5}};

    private static byte[] digest(byte[] bytes) throws Exception { return MessageDigest.getInstance("SHA-256").digest(bytes); }
    private static double mean(double[] v) { return Arrays.stream(v).average().orElseThrow(); }
    private static double margin(double[] v) {
        double m = mean(v), s = 0; for (double x : v) s += (x - m) * (x - m);
        return 1.972 * Math.sqrt(s / (v.length - 1) / v.length);
    }
    private static double[] d(long[] v) { return Arrays.stream(v).asDoubleStream().toArray(); }

    @SuppressWarnings("unchecked")
    private static Map<Long, ?> table(Learner learner) throws Exception {
        Field relations = Learner.class.getDeclaredField("relations"); relations.setAccessible(true);
        Object model = relations.get(learner);
        if (model == null) throw new IOException("Checkpoint has no v6-v11 relational tables (not a v8-family model)");
        Field table = model.getClass().getDeclaredField("table"); table.setAccessible(true);
        return (Map<Long, ?>) table.get(model);
    }

    public static void main(String[] args) throws Exception {
        Path file = Path.of(args[0]), output = Path.of(args[1]);
        if (Files.exists(output)) throw new IOException("Choose a new analysis output directory");
        Files.createDirectories(output);
        byte[] fileHash = digest(Files.readAllBytes(file));
        long[] seeds = new long[COUNT]; RandomSource stream = new RandomSource(SEED);
        for (int i = 0; i < COUNT; i++) seeds[i] = stream.nextLong();
        List<String> summary = new ArrayList<>();
        summary.add("Model " + file + " SHA256 " + HexFormat.of().formatHex(fileHash));
        summary.add("Seed-stream initializer " + SEED + "; " + COUNT + " identical fresh seeds per arm; greedy frozen play.");
        long[][] results = new long[ARMS.length][];
        try (var csv = Files.newBufferedWriter(output.resolve("scores.csv"), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW)) {
            csv.write("arm,seed_index,game_seed,score\n");
            for (int arm = 0; arm < ARMS.length; arm++) {
                var state = Checkpoint.load(file); // fresh in-memory copy per arm; file is never written
                if (arm == 0) {
                    summary.add("Learner: " + state.learner.learningMethod() + "; training games " + state.games.size());
                    Set<Long> existing = new HashSet<>(); for (var g : state.games) existing.add(g.seed());
                    RandomSource validation = new RandomSource(state.seed ^ 0x4556414c55415445L);
                    for (int i = 0; i < state.evaluationGames; i++) existing.add(validation.nextLong());
                    for (long s : seeds) if (existing.contains(s)) throw new IOException("Seed overlaps training/validation");
                }
                Map<Long, ?> table = table(state.learner);
                int before = table.size(); Set<Integer> remove = new HashSet<>(); for (int f : REMOVE[arm]) remove.add(f);
                Map<Integer, Integer> perFamily = new TreeMap<>();
                for (long key : table.keySet()) perFamily.merge((int) (key >>> 56), 1, Integer::sum);
                table.keySet().removeIf(key -> remove.contains((int) (key >>> 56)));
                if (arm == 0) summary.add("Relational entries per family: " + perFamily);
                if (ARMS[arm].equals("patterns-only")) for (String name : new String[]{"additive", "preview"}) {
                    Field f = Learner.class.getDeclaredField(name); f.setAccessible(true);
                    Object model = f.get(state.learner); if (model == null) continue;
                    Field w = model.getClass().getDeclaredField("weights"); w.setAccessible(true);
                    Arrays.fill((double[]) w.get(model), 0.0);
                }
                long started = System.nanoTime();
                System.out.println("Arm " + ARMS[arm] + ": removed " + (before - table.size()) + " of " + before + " entries; playing...");
                long[] scores = results[arm] = Trainer.evaluateAgent(state.learner, COUNT, SEED);
                for (int i = 0; i < COUNT; i++) csv.write(ARMS[arm] + "," + (i + 1) + "," + seeds[i] + "," + scores[i] + "\n");
                csv.flush();
                long[] o = scores.clone(); Arrays.sort(o);
                String line = String.format(Locale.ROOT, "%-12s mean %8.0f +/- %5.0f; median %7.0f; below 5000 %3d; removed %d entries; %.0f s",
                        ARMS[arm], mean(d(scores)), margin(d(scores)), (o[99] + o[100]) / 2.0,
                        Arrays.stream(scores).filter(s -> s < 5000).count(),
                        before - table.size(), (System.nanoTime() - started) / 1e9);
                summary.add(line); System.out.println(line);
            }
        }
        for (int arm = 1; arm < ARMS.length; arm++) {
            double[] diff = new double[COUNT]; for (int i = 0; i < COUNT; i++) diff[i] = results[arm][i] - results[0][i];
            String line = String.format(Locale.ROOT, "Paired %s minus unchanged: %.0f +/- %.0f", ARMS[arm], mean(diff), margin(diff));
            summary.add(line); System.out.println(line);
        }
        if (!Arrays.equals(fileHash, digest(Files.readAllBytes(file)))) throw new AssertionError("Source checkpoint changed");
        summary.add("Source checkpoint unchanged after run.");
        Files.write(output.resolve("summary.txt"), summary, StandardCharsets.UTF_8);
    }
}
