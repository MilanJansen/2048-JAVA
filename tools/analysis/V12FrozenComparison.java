package analysis;

import game.RandomSource;
import learning.Learner;
import training.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Exactly three existing policies × 200 preselected fresh seeds. No training or checkpoint writes. */
public final class V12FrozenComparison {
    private static final long SEED=202609051731L;
    private static final int COUNT=200;
    private static byte[] digest(byte[] bytes) throws Exception {return MessageDigest.getInstance("SHA-256").digest(bytes);}
    private static byte[] learnerDigest(Learner learner) throws Exception {
        var bytes=new ByteArrayOutputStream();learner.write(new DataOutputStream(bytes));return digest(bytes.toByteArray());
    }
    private static double mean(long[] scores) {return Arrays.stream(scores).average().orElseThrow();}
    private static double margin(double[] values) {
        double mean=Arrays.stream(values).average().orElseThrow(),sum=0;
        for(double x:values)sum+=(x-mean)*(x-mean);
        return 1.972*Math.sqrt(sum/(values.length-1)/values.length);
    }
    public static void main(String[] args) throws Exception {
        Path source=Path.of(args[0]),output=Path.of(args[1]);
        if(Files.exists(output))throw new IOException("Choose a new analysis output directory");
        Files.createDirectories(output);
        long[] seeds=new long[COUNT];RandomSource stream=new RandomSource(SEED);
        for(int i=0;i<COUNT;i++)seeds[i]=stream.nextLong();
        int[] games={2900,3000,3100};long[][] results=new long[games.length][];
        List<String> summary=new ArrayList<>();summary.add("Fixed seed-stream initializer: "+SEED+"; 200 identical fresh seeds per checkpoint; 600 frozen games total.");
        List<String> hashes=new ArrayList<>();
        try(var csv=Files.newBufferedWriter(output.resolve("scores.csv"),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW)) {
            csv.write("checkpoint,seed_index,game_seed,score\n");
            for(int index=0;index<games.length;index++) {
                Path file=source.resolve("checkpoints").resolve(String.format(Locale.ROOT,"game-%07d.model",games[index]));
                byte[] fileHash=digest(Files.readAllBytes(file));var state=Checkpoint.load(file);
                if(state.games.size()!=games[index]||!state.learner.relativeLearning())throw new IOException("Unexpected checkpoint");
                Set<Long> existing=new HashSet<>();for(var game:state.games)existing.add(game.seed());
                RandomSource validation=new RandomSource(state.seed^0x4556414c55415445L);
                for(int i=0;i<state.evaluationGames;i++)existing.add(validation.nextLong());
                for(long seed:seeds)if(existing.contains(seed))throw new IOException("Evaluation seed overlaps historical training/validation");
                byte[] before=learnerDigest(state.learner);long started=System.nanoTime();
                System.out.println("Evaluating checkpoint "+games[index]+" on the fixed 200 seeds...");System.out.flush();
                long[] scores=results[index]=Trainer.evaluateAgent(state.learner,COUNT,SEED);
                if(!Arrays.equals(before,learnerDigest(state.learner)))throw new AssertionError("Frozen evaluation modified learner state");
                if(!Arrays.equals(fileHash,digest(Files.readAllBytes(file))))throw new AssertionError("Source checkpoint changed");
                hashes.add(file+" SHA256 "+HexFormat.of().formatHex(fileHash));
                for(int i=0;i<COUNT;i++)csv.write(games[index]+","+(i+1)+","+seeds[i]+","+scores[i]+"\n");csv.flush();
                long[] ordered=scores.clone();Arrays.sort(ordered);
                String line=String.format(Locale.ROOT,"Checkpoint %d: mean %.2f; approximate 95%% margin %.2f; median %.1f; below 5000 %d/%d; best %d; seconds %.2f; learner/source unchanged",
                        games[index],mean(scores),margin(Arrays.stream(scores).asDoubleStream().toArray()),(ordered[99]+ordered[100])/2.0,
                        Arrays.stream(scores).filter(s->s<5000).count(),COUNT,ordered[199],(System.nanoTime()-started)/1e9);
                summary.add(line);System.out.println(line);System.out.flush();
            }
        }
        for(int[] pair:new int[][]{{0,1},{1,2},{0,2}}) {
            double[] differences=new double[COUNT];int better=0,worse=0;
            for(int i=0;i<COUNT;i++) {differences[i]=results[pair[1]][i]-results[pair[0]][i];if(differences[i]>0)better++;if(differences[i]<0)worse++;}
            String line=String.format(Locale.ROOT,"Paired %d -> %d: change %+.2f; approximate 95%% margin %.2f; improved %d, worsened %d, tied %d",
                    games[pair[0]],games[pair[1]],Arrays.stream(differences).average().orElseThrow(),margin(differences),better,worse,COUNT-better-worse);
            summary.add(line);System.out.println(line);
        }
        summary.add("Intervals use paired game-score differences where stated, approximate t(199)=1.972, without multiple-comparison adjustment.");
        summary.add("Same seeds supply common randomness; policies can visit different boards and therefore receive tiles at different physical cells.");
        Files.write(output.resolve("summary.txt"),summary,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        Files.write(output.resolve("source-sha256.txt"),hashes,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        System.out.println("Finished. Results: "+output.toAbsolutePath());
    }
}
