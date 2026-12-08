package learning;

import training.*;
import game.*;
import java.io.*;
import java.nio.file.*;
import java.lang.management.ManagementFactory;
import java.util.*;

/** Resolve the predeclared >15% microbenchmark concern with longer fixed-work timings; no games or training. */
public final class ContextualExperimentFollowup {
    private static byte[] bytes(Learner learner) throws IOException {
        var bytes=new ByteArrayOutputStream();learner.write(new DataOutputStream(bytes));return bytes.toByteArray();
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path run=Path.of(args[0]),output=Path.of(args[1]);
        var sampling=ContextualNeighbourExperiment.class.getDeclaredMethod("sampleBoards",Path.class);sampling.setAccessible(true);sampling.invoke(null,run);
        var field=ContextualNeighbourExperiment.class.getDeclaredField("boards");field.setAccessible(true);var boards=(List<byte[]>)field.get(null);
        Learner[] learners={Checkpoint.load(output.resolve("v12/latest.model")).learner,Checkpoint.load(output.resolve("contextual/latest.model")).learner};
        String[] names={"v12","contextual"};byte[][] initial={bytes(learners[0]),bytes(learners[1])};
        var clock=ManagementFactory.getThreadMXBean();if(clock.isCurrentThreadCpuTimeSupported()&&!clock.isThreadCpuTimeEnabled())clock.setThreadCpuTimeEnabled(true);
        double checksum=0;
        try(var csv=new PrintWriter(Files.newBufferedWriter(output.resolve("longer-inference-benchmark.csv"),StandardOpenOption.CREATE_NEW))) {
            csv.println("arm,round,board_decisions,wall_ms,thread_cpu_ms");
            for(int round=-2;round<6;round++)for(int order=0;order<2;order++) {
                int arm=Math.floorMod(round+order,2),passes=round<0?32:128;long cpu=clock.getCurrentThreadCpuTime(),wall=System.nanoTime();
                for(int pass=0;pass<passes;pass++)for(byte[] cells:boards)for(double v:learners[arm].predictions(Board.fromCells(cells)))if(Double.isFinite(v))checksum+=v;
                if(round>=0)csv.printf(Locale.ROOT,"%s,%d,%d,%.4f,%.4f%n",names[arm],round+1,passes*boards.size(),(System.nanoTime()-wall)/1e6,(clock.getCurrentThreadCpuTime()-cpu)/1e6);
            }
        }
        for(int arm=0;arm<2;arm++)if(!Arrays.equals(initial[arm],bytes(learners[arm])))throw new AssertionError("Benchmark changed learner");
        System.out.printf(Locale.ROOT,"Fixed-work benchmark complete; no games/training; checksum %.3f%n",checksum);
        // First experiment build reported incremental time in checkpoint metadata despite retaining the old game history.
        // Restore the inherited elapsed time in those generated experiment files only; learner payloads stay identical.
        Path marker=output.resolve("checkpoint-timing-normalized.txt");
        if(args.length>2&&args[2].equals("--repair-first-build-timing")&&!Files.exists(marker)) {
            long inherited=Checkpoint.load(run.resolve("checkpoints/game-0003000.model")).trainingMillis;
            for(String name:names)try(var files=Files.list(output.resolve(name))) {
                for(Path file:files.filter(p->p.getFileName().toString().endsWith(".model")).toList()) {
                    var state=Checkpoint.load(file);byte[] before=bytes(state.learner);state.trainingMillis+=inherited;
                    Checkpoint.save(file,state);if(!Arrays.equals(before,bytes(Checkpoint.load(file).learner)))throw new AssertionError("Metadata repair changed learner");
                }
            }
            Files.writeString(marker,"Added source checkpoint's "+inherited+" ms to generated checkpoints, matching their retained 3000-game history. Experimental active_ms CSVs remain incremental. Learner payloads verified unchanged.\n",StandardOpenOption.CREATE_NEW);
        }
    }
}
