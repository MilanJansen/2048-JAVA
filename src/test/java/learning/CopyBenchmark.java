package learning;

import training.Checkpoint;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.*;

/** Optional benchmark; also runs against the archived v6 jar using its public copy API. */
public final class CopyBenchmark {
    public static void main(String[] args) throws Exception {
        Learner learner = Checkpoint.load(Path.of(args[0])).learner;
        var field = Learner.class.getDeclaredField("relations"); field.setAccessible(true);
        RelationalModel source = (RelationalModel) field.get(learner), destination = new RelationalModel();
        for (int i = 0; i < 100; i++) destination.copyWeightsFrom(source);
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().getId();
        double[] millis = new double[5], allocation = new double[5]; int copies = 200;
        for (int round = 0; round < millis.length; round++) {
            long bytes = bean.getThreadAllocatedBytes(thread), start = System.nanoTime();
            for (int i = 0; i < copies; i++) destination.copyWeightsFrom(source);
            millis[round] = (System.nanoTime() - start) / 1e6 / copies;
            allocation[round] = (bean.getThreadAllocatedBytes(thread) - bytes) / (double) copies;
        }
        Arrays.sort(millis); Arrays.sort(allocation);
        System.out.printf(Locale.ROOT, "entries=%d median_ms_per_copy=%.4f bytes_per_copy=%.0f%n", destination.parameters(), millis[2], allocation[2]);
        var tableField = RelationalModel.class.getDeclaredField("table"); tableField.setAccessible(true);
        Map<?, ?> table = (Map<?, ?>) tableField.get(source); Map<Long, double[]> gradient = new HashMap<>();
        for (Object key : table.keySet()) {
            gradient.put((Long) key, new double[]{.01, .01}); if (gradient.size() == 5000) break;
        }
        for (int i = 0; i < 50; i++) { source.apply(gradient, 1); destination.copyWeightsFrom(source); }
        for (int round = 0; round < millis.length; round++) {
            long bytes = bean.getThreadAllocatedBytes(thread), start = System.nanoTime();
            for (int i = 0; i < copies; i++) { source.apply(gradient, 1); destination.copyWeightsFrom(source); }
            millis[round] = (System.nanoTime() - start) / 1e6 / copies;
            allocation[round] = (bean.getThreadAllocatedBytes(thread) - bytes) / (double) copies;
        }
        Arrays.sort(millis); Arrays.sort(allocation);
        System.out.printf(Locale.ROOT, "changed_entries=%d median_ms_update_and_copy=%.4f bytes_per_cycle=%.0f%n", gradient.size(), millis[2], allocation[2]);
    }
}
