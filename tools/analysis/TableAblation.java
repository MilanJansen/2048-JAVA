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
 * Frozen ablation for v8-family (RelationalModel) and v12/v13 (RelativeModel) checkpoints.
 * Each arm reloads the checkpoint in memory, removes sparse table families (a removed entry predicts 0,
 * like an untrained entry) and plays the same 200 fresh seeds greedily. No training; the file is never written.
 * Arm spec: name=item,item,...  where item is a family number, "size" (v13 size coefficients),
 * "preview" (zero preview weights/trust) or "facts" (zero v8 named board-fact curves).
 * Usage: java -cp target/classes:target/analysis analysis.TableAblation model newOutputDir unchanged= no-patterns=5,6 ...
 */
public final class TableAblation {
    private static final long SEED = 202612081946L; // same seeds as V8TableAblation
    private static final int COUNT = 200;
    private static final long SIZE = 1L << 55;

    private static byte[] digest(byte[] bytes) throws Exception { return MessageDigest.getInstance("SHA-256").digest(bytes); }
    private static double mean(double[] v) { return Arrays.stream(v).average().orElseThrow(); }
    private static double margin(double[] v) {
        double m = mean(v), s = 0; for (double x : v) s += (x - m) * (x - m);
        return 1.972 * Math.sqrt(s / (v.length - 1) / v.length);
    }
    private static double[] d(long[] v) { return Arrays.stream(v).asDoubleStream().toArray(); }
    private static Object field(Object owner, Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name); f.setAccessible(true); return f.get(owner);
    }

    public static void main(String[] args) throws Exception {
        Path file = Path.of(args[0]), output = Path.of(args[1]);
        if (Files.exists(output)) throw new IOException("Choose a new analysis output directory");
        Files.createDirectories(output);
        byte[] fileHash = digest(Files.readAllBytes(file));
        long[] seeds = new long[COUNT]; RandomSource stream = new RandomSource(SEED);
        for (int i = 0; i < COUNT; i++) seeds[i] = stream.nextLong();
        String[] names = new String[args.length - 2]; List<Set<String>> items = new ArrayList<>();
        for (int i = 2; i < args.length; i++) {
            String[] parts = args[i].split("=", 2); names[i - 2] = parts[0];
            Set<String> set = new HashSet<>(); if (parts.length > 1) for (String x : parts[1].split(",")) if (!x.isBlank()) set.add(x.trim());
            items.add(set);
        }
        List<String> summary = new ArrayList<>();
        summary.add("Model " + file + " SHA256 " + HexFormat.of().formatHex(fileHash));
        summary.add("Seed-stream initializer " + SEED + "; " + COUNT + " identical fresh seeds per arm; greedy frozen play.");
        long[][] results = new long[names.length][];
        try (var csv = Files.newBufferedWriter(output.resolve("scores.csv"), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW)) {
            csv.write("arm,seed_index,game_seed,score\n");
            for (int arm = 0; arm < names.length; arm++) {
                var state = Checkpoint.load(file);
                Learner learner = state.learner;
                if (arm == 0) {
                    summary.add("Learner: " + learner.learningMethod() + "; training games " + state.games.size());
                    Set<Long> existing = new HashSet<>(); for (var g : state.games) existing.add(g.seed());
                    RandomSource validation = new RandomSource(state.seed ^ 0x4556414c55415445L);
                    for (int i = 0; i < state.evaluationGames; i++) existing.add(validation.nextLong());
                    for (long s : seeds) if (existing.contains(s)) throw new IOException("Seed overlaps training/validation");
                }
                Object relative = field(learner, Learner.class, "relative"), relations = field(learner, Learner.class, "relations");
                Object model = relative != null ? relative : relations;
                if (model == null) throw new IOException("No relational/relative tables in this checkpoint");
                @SuppressWarnings("unchecked") Map<Long, ?> table = (Map<Long, ?>) field(model, model.getClass(), "table");
                Set<String> remove = items.get(arm);
                if (arm == 0) {
                    Map<String, Integer> perFamily = new TreeMap<>();
                    for (long key : table.keySet()) perFamily.merge((key >>> 56) + ((key & SIZE) != 0 && relative != null ? "s" : ""), 1, Integer::sum);
                    summary.add("Entries per family (s = size coefficient): " + perFamily);
                }
                int before = table.size();
                table.keySet().removeIf(key -> remove.contains(String.valueOf(key >>> 56)) || (relative != null && remove.contains("size") && (key & SIZE) != 0));
                if (remove.contains("preview")) {
                    if (relative != null) Arrays.fill((double[]) field(relative, relative.getClass(), "trust"), 0.0);
                    Object preview = field(learner, Learner.class, "preview");
                    if (preview != null) Arrays.fill((double[]) field(preview, preview.getClass(), "weights"), 0.0);
                }
                if (remove.contains("facts")) {
                    Object additive = field(learner, Learner.class, "additive");
                    if (additive != null) Arrays.fill((double[]) field(additive, additive.getClass(), "weights"), 0.0);
                }
                long started = System.nanoTime();
                System.out.println("Arm " + names[arm] + " " + remove + ": removed " + (before - table.size()) + " of " + before + " entries; playing...");
                long[] scores = results[arm] = Trainer.evaluateAgent(learner, COUNT, SEED);
                for (int i = 0; i < COUNT; i++) csv.write(names[arm] + "," + (i + 1) + "," + seeds[i] + "," + scores[i] + "\n");
                csv.flush();
                long[] o = scores.clone(); Arrays.sort(o);
                String line = String.format(Locale.ROOT, "%-14s %-22s mean %8.0f +/- %5.0f; median %7.0f; below 5000 %3d; removed %d entries; %.0f s",
                        names[arm], remove, mean(d(scores)), margin(d(scores)), (o[99] + o[100]) / 2.0,
                        Arrays.stream(scores).filter(s -> s < 5000).count(), before - table.size(), (System.nanoTime() - started) / 1e9);
                summary.add(line); System.out.println(line);
            }
        }
        for (int arm = 1; arm < names.length; arm++) {
            double[] diff = new double[COUNT]; for (int i = 0; i < COUNT; i++) diff[i] = results[arm][i] - results[0][i];
            String line = String.format(Locale.ROOT, "Paired %s minus %s: %.0f +/- %.0f", names[arm], names[0], mean(diff), margin(diff));
            summary.add(line); System.out.println(line);
        }
        if (!Arrays.equals(fileHash, digest(Files.readAllBytes(file)))) throw new AssertionError("Source checkpoint changed");
        summary.add("Source checkpoint unchanged after run.");
        Files.write(output.resolve("summary.txt"), summary, StandardCharsets.UTF_8);
    }
}
