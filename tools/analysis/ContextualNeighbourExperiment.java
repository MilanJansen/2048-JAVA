package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** One predeclared paired continuation. See docs/analysis/2026-09-06-contextual-neighbours-plan.md. */
public final class ContextualNeighbourExperiment {
    private static final int GAMES=500,EVALUATIONS=200;
    private static final long TRAIN_SEED=202609060202L,EVAL_SEED=202609060101L;
    private static long inheritedTrainingMillis;
    private record Probe(byte[] cells,int action,long earned) {}
    private static final List<byte[]> boards=new ArrayList<>();
    private static final List<Probe> probes=new ArrayList<>();
    private static byte[] bytes(Learner learner) throws IOException {
        var bytes=new ByteArrayOutputStream();learner.write(new DataOutputStream(bytes));return bytes.toByteArray();
    }
    private static RelativeModel model(Learner learner) throws Exception {
        var field=Learner.class.getDeclaredField("relative");field.setAccessible(true);return (RelativeModel)field.get(learner);
    }
    private static double probeError(Learner learner) throws Exception {
        double error=0;var model=model(learner);for(var p:probes)error+=model.evaluate(p.cells,p.action).total()*256-p.earned;return error/probes.size();
    }
    private static double mean(long[] values){return Arrays.stream(values).average().orElseThrow();}
    private static String comparison(long[] a,long[] b) {
        double mean=0,ss=0;for(int i=0;i<a.length;i++)mean+=b[i]-a[i];mean/=a.length;
        for(int i=0;i<a.length;i++){double d=b[i]-a[i]-mean;ss+=d*d;}
        double margin=1.972*Math.sqrt(ss/(a.length-1)/a.length);
        return String.format(Locale.ROOT,"candidate-minus-v12 %+.2f; approximate paired 95%% interval [%.2f, %.2f]",mean,mean-margin,mean+margin);
    }
    private static void sampleBoards(Path run) throws IOException {
        List<byte[]> all=new ArrayList<>();
        for(String line:Files.readAllLines(run.resolve("review-moves.csv"))) {
            int split=line.indexOf(",\"[");if(split<0)continue;
            int game=Integer.parseInt(line.substring(0,line.indexOf(',')));if(game<2500||game>3100)continue;
            String[] values=line.substring(split+3,line.length()-2).split(",\\s*");byte[] cells=new byte[16];for(int i=0;i<16;i++)cells[i]=Byte.parseByte(values[i]);all.add(cells);
        }
        for(int i=0;i<256;i++) {
            byte[] cells=all.get(i*all.size()/256);boards.add(cells);Board board=Board.fromCells(cells);
            for(Direction d:Direction.values())if((board.legalMask()&(1<<d.ordinal()))!=0) {
                Board after=board.slide(d);if(RelativeFeatures.terminalRisk(after.cells())==10)probes.add(new Probe(cells,d.ordinal(),after.score()));
            }
        }
        if(probes.size()!=30)throw new IllegalStateException("Expected the existing 30 fixed terminal probes");
    }
    private static void checkSeeds(TrainingState source,Path run) throws IOException {
        Set<Long> used=new HashSet<>();List<String> lines=Files.readAllLines(run.resolve("games.csv"));
        String[] header=lines.get(0).split(",");int seedColumn=Arrays.asList(header).indexOf("seed");
        if(seedColumn<0)throw new IOException("Missing training seed column");
        for(String line:lines.subList(1,lines.size()))used.add(Long.parseLong(line.split(",")[seedColumn]));
        for(long initializer:new long[]{source.seed^0x4556414c55415445L,202609051731L}) {
            var rng=new RandomSource(initializer);for(int i=0;i<(initializer==202609051731L?200:source.evaluationGames);i++)used.add(rng.nextLong());
        }
        for(var spec:new long[][]{{TRAIN_SEED,GAMES},{EVAL_SEED,EVALUATIONS}}) {
            var rng=new RandomSource(spec[0]);for(int i=0;i<spec[1];i++)if(!used.add(rng.nextLong()))throw new IOException("Seed overlap");
        }
    }
    private static long train(TrainingState state,PrintWriter csv,String arm) {
        long started=System.nanoTime(),seed=state.gameRandom.nextLong();var rng=new RandomSource(seed);Board board=Board.start(rng);state.learner.beginEpisode();
        List<OutcomeReview.Step> steps=new ArrayList<>();int selections=0;
        while(!board.gameOver()) {
            var decision=state.learner.trainingDecision(board);if(decision.exploratory())selections++;
            steps.add(new OutcomeReview.Step(board.cells(),decision.action(),board.score(),decision.prediction(),decision.exploratory()));
            Board next=board.step(Direction.at(decision.action()),rng);state.learner.observe(board,decision.action(),next);board=next;
        }
        byte[][] cells=new byte[steps.size()][];int[] actions=new int[steps.size()];long[] scores=new long[steps.size()];boolean[] exploratory=new boolean[steps.size()];double[] predictions=new double[steps.size()];
        for(int i=0;i<steps.size();i++){var s=steps.get(i);cells[i]=s.cells();actions[i]=s.action();scores[i]=s.scoreBefore();exploratory[i]=s.exploratory();predictions[i]=s.prediction();}
        int game=state.games.size()+1;
        state.learner.completeEpisode(cells,actions,scores,board.score(),game,exploratory,predictions);
        var report=state.learner.explorationReport();long elapsed=System.nanoTime()-started;
        state.games.add(new TrainingState.GameResult(game,state.session,seed,board.score(),board.maxTile(),board.moves(),selections/(double)board.moves(),state.learner.loss(),report));
        csv.printf(Locale.ROOT,"%s,%d,%d,%d,%d,%s,%.3f%n",arm,game,seed,board.score(),board.moves(),report.group(),elapsed/1e6);
        return elapsed;
    }
    private static long[] evaluate(TrainingState state,int added,String arm,Path output,PrintWriter csv,PrintWriter metrics,long nanos,long initialMoves) throws Exception {
        byte[] before=bytes(state.learner);long[] scores=Trainer.evaluateAgent(state.learner,EVALUATIONS,EVAL_SEED);
        if(!Arrays.equals(before,bytes(state.learner)))throw new AssertionError("Evaluation changed learner");
        for(int i=0;i<scores.length;i++)csv.printf("%s,%d,%d,%d%n",arm,added,i+1,scores[i]);csv.flush();
        long moves=state.learner.steps()-initialMoves;double error=probeError(state.learner);
        metrics.printf(Locale.ROOT,"%s,%d,%.3f,%d,%.3f,%d,%.3f,%.6f,%d%n",arm,added,mean(scores),Arrays.stream(scores).filter(s->s<5000).count(),error,moves,nanos/1e6,moves==0?0:nanos/1e6/moves,model(state.learner).parameters());metrics.flush();
        state.trainingMillis=inheritedTrainingMillis+nanos/1_000_000;
        long[] random=state.evaluations.isEmpty()?Trainer.evaluateAgent(null,EVALUATIONS,EVAL_SEED):state.evaluations.get(0).randomScores();
        var evaluation=new TrainingState.Evaluation(state.games.size(),scores,random);state.evaluations.add(evaluation);
        Path directory=output.resolve(arm);Files.createDirectories(directory);
        boolean improved=evaluation.mean()>state.bestEvaluation;if(improved)state.bestEvaluation=evaluation.mean();
        Checkpoint.save(directory.resolve("latest.model"),state);
        Checkpoint.save(directory.resolve("game-"+state.games.size()+".model"),state);
        if(improved)Checkpoint.save(directory.resolve("best.model"),state);
        System.out.printf(Locale.ROOT,"%s +%d: frozen mean %.1f, terminal error %.1f, %.4f training ms/move%n",arm,added,mean(scores),error,moves==0?0:nanos/1e6/moves);System.out.flush();
        return scores;
    }
    public static void main(String[] args) throws Exception {
        Path run=Path.of(args[0]),output=Path.of(args[1]);Trainer.requireNewDirectory(output);
        Path checkpoint=run.resolve("checkpoints/game-0003000.model");var digest=MessageDigest.getInstance("SHA-256");byte[] hash=digest.digest(Files.readAllBytes(checkpoint));
        TrainingState original=Checkpoint.load(checkpoint);inheritedTrainingMillis=original.trainingMillis;checkSeeds(original,run);sampleBoards(run);
        TrainingState[] states=new TrainingState[2];String[] names={"v12","contextual"};long[] nanos=new long[2];long initialMoves=original.learner.steps();
        for(int arm=0;arm<2;arm++) {
            var state=states[arm]=new TrainingState(EVAL_SEED^0x4556414c55415445L,250,EVALUATIONS);
            state.learner=Checkpoint.load(checkpoint).learner;state.games.addAll(original.games);state.session=original.session+1;state.gameRandom=new RandomSource(TRAIN_SEED);state.reviewEnabled=false;
            if(arm==1)state.learner.useContextualNeighboursForExperiment();
        }
        for(byte[] cells:boards)if(!Arrays.equals(states[0].learner.predictions(Board.fromCells(cells)),states[1].learner.predictions(Board.fromCells(cells))))throw new AssertionError("Migration changed initial predictions");
        Files.copy(Path.of("docs/analysis/2026-09-06-contextual-neighbours-plan.md"),output.resolve("plan.md"));
        Files.writeString(output.resolve("source-sha256.txt"),checkpoint+" SHA256 "+HexFormat.of().formatHex(hash));
        try(var training=new PrintWriter(Files.newBufferedWriter(output.resolve("training.csv")));
            var evaluation=new PrintWriter(Files.newBufferedWriter(output.resolve("evaluation.csv")));
            var metrics=new PrintWriter(Files.newBufferedWriter(output.resolve("metrics.csv")));
            var summary=new PrintWriter(Files.newBufferedWriter(output.resolve("summary.txt")))) {
            training.println("arm,game,seed,score,moves,exploration,active_ms");evaluation.println("arm,added_games,seed_index,score");metrics.println("arm,added_games,mean,below5000,terminal_error,moves,active_ms,ms_per_move,parameters");
            summary.println("One 500-game continuation per arm; not a multi-training-seed confirmation. Evaluation uses the preselected fresh 200-seed set at every observation.");
            long[][] results=new long[2][];for(int arm=0;arm<2;arm++)results[arm]=evaluate(states[arm],0,names[arm],output,evaluation,metrics,0,initialMoves);
            if(!Arrays.equals(results[0],results[1]))throw new AssertionError("Migrated frozen play differs");
            for(int block=0;block<GAMES/25;block++) {
                for(int order=0;order<2;order++) {
                    int arm=(block+order)%2;for(int game=0;game<25;game++)nanos[arm]+=train(states[arm],training,names[arm]);
                }
                training.flush();int added=(block+1)*25;
                System.out.printf("Completed %d / %d training games per arm%n",added,GAMES);System.out.flush();
                if(added%250==0) {
                    for(int arm=0;arm<2;arm++)results[arm]=evaluate(states[arm],added,names[arm],output,evaluation,metrics,nanos[arm],initialMoves);
                    String line="At +"+added+": "+comparison(results[0],results[1]);summary.println(line);summary.flush();System.out.println(line);System.out.flush();
                }
            }
            // Fixed boards, independent of different game lengths. Alternating order; first two rounds warm up.
            double[][] timings=new double[2][6];double checksum=0;
            for(int repeat=0;repeat<8;repeat++)for(int order=0;order<2;order++) {
                int arm=(repeat+order)%2;long start=System.nanoTime();
                for(int pass=0;pass<4;pass++)for(byte[] cells:boards)for(double v:states[arm].learner.predictions(Board.fromCells(cells)))if(Double.isFinite(v))checksum+=v;
                if(repeat>=2)timings[arm][repeat-2]=(System.nanoTime()-start)/1e6;
            }
            for(int arm=0;arm<2;arm++){Arrays.sort(timings[arm]);summary.printf(Locale.ROOT,"%s fixed 1024 board decisions, six timings ms %s; median %.3f%n",names[arm],Arrays.toString(timings[arm]),(timings[arm][2]+timings[arm][3])/2);}
            summary.printf(Locale.ROOT,"Inference checksum %.3f%n",checksum);
            for(int arm=0;arm<2;arm++) {
                var loaded=Checkpoint.load(output.resolve(names[arm]).resolve("latest.model"));
                if(!Arrays.equals(bytes(loaded.learner),bytes(states[arm].learner)))throw new AssertionError("Final checkpoint did not round-trip");
            }
            if(!Arrays.equals(hash,digest.digest(Files.readAllBytes(checkpoint))))throw new AssertionError("Source checkpoint changed");
            summary.println("Source checkpoint unchanged; final checkpoints round-trip exactly. No additional variants or games beyond the declared budget.");
        }
        System.out.println(Files.readString(output.resolve("summary.txt")));
    }
}
