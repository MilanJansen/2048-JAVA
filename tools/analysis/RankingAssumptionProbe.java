package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.lang.reflect.*;
import java.security.MessageDigest;
import java.util.*;

/** Small independent probes of information loss, attribution overlap and preview feasibility. No training. */
public final class RankingAssumptionProbe {
    private static final Path RUN=Path.of("runs/experiment-20260905-125350_v12");
    private static final Path BASE=Path.of("runs/experiment-20260906-contextual-neighbours/contextual/game-3500.model");
    private static final Path EARLIER=BASE.resolveSibling("game-3250.model");
    private static final long SEED=202609060606L;
    private static Object field(Object object,String name) throws Exception {
        var f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
    }
    private static byte[] bytes(Learner learner) throws Exception {
        var out=new ByteArrayOutputStream();learner.write(new DataOutputStream(out));return out.toByteArray();
    }
    private static List<byte[]> sample() throws Exception {
        var method=ContextualNeighbourExperiment.class.getDeclaredMethod("sampleBoards",Path.class);method.setAccessible(true);method.invoke(null,RUN);
        var f=ContextualNeighbourExperiment.class.getDeclaredField("boards");f.setAccessible(true);
        @SuppressWarnings("unchecked") var boards=(List<byte[]>)f.get(null);return boards;
    }
    private static double legalProbability(Board after,Direction direction) {
        double probability=0;for(var s:after.spawnOutcomes())if((s.board().legalMask()&(1<<direction.ordinal()))!=0)probability+=s.probability();return probability;
    }
    private static double twoMoves(Board board) {
        double score=0;for(var s:board.slide(Direction.UP).spawnOutcomes())score+=s.probability()*s.board().slide(Direction.LEFT).score();return score;
    }
    private static void scale(RelativeModel model,PrintWriter report) {
        // Each board can result from a downward slide followed by a legal 2/4 spawn in the upper-right cell.
        Board small=Board.of(0,0,0,2,0,0,0,0,512,0,512,0,64,0,64,0);
        byte[] doubled=small.cells();for(int i=0;i<16;i++)if(doubled[i]>0)doubled[i]++;
        Board large=Board.fromCells(doubled);var a=model.evaluate(small.cells(),Direction.UP.ordinal());var b=model.evaluate(large.cells(),Direction.UP.ordinal());
        boolean same=Arrays.equals(a.facts().after().keys(),b.facts().after().keys())&&Arrays.equals(a.facts().transition(),b.facts().transition());
        for(int i=0;i<a.facts().continuations().length;i++)same&=Arrays.equals(a.facts().continuations()[i].end().keys(),b.facts().continuations()[i].end().keys());
        if(!same||a.total()!=b.total())throw new AssertionError("Scale alias fixture no longer aliases");
        report.printf(Locale.ROOT,"All first-slide, transition and continuation keys identical: %s%n512/1024 maximum boards: UP predictions %.3f / %.3f points%n",same,a.total()*256,b.total()*256);
        double low=twoMoves(small),high=twoMoves(large);
        report.printf(Locale.ROOT,"Actual expected points over UP, required spawn, LEFT: %.6f / %.6f%n",low,high);
        report.printf(Locale.ROOT,"Any identical scalar prediction for this two-move task has minimum mean squared error %.6f%n",Math.pow((high-low)/2,2));
        report.printf(Locale.ROOT,"The same observations with max-tile score units have normalized targets %.6f / %.6f; one fitted scalar represents both exactly.%n",low/small.maxTile(),high/large.maxTile());
        report.println("This is an exact finite-horizon information test, not a full-game target or a claim that greedy merging is the correct strategy. No learned weights were updated.");
        report.println("Small board exponents: "+Arrays.toString(small.cells()));report.println("Large board exponents: "+Arrays.toString(large.cells()));
    }
    @SuppressWarnings("unchecked")
    private static void overlap(RelativeModel model,List<byte[]> boards,PrintWriter report) throws Exception {
        Set<Long> keys=new HashSet<>();double[][] before=new double[boards.size()][];
        for(int i=0;i<boards.size();i++) {
            byte[] b=boards.get(i);before[i]=model.predict(b);
            for(int a=0;a<4;a++)if(Double.isFinite(before[i][a])) {
                var e=model.evaluate(b,a);for(long k:e.facts().before().keys())keys.add(k);for(long k:e.facts().after().keys())keys.add(k);
                for(var next:e.facts().continuations())for(long k:next.end().keys())keys.add(k);
            }
        }
        var table=(Map<Long,Object>)field(model,"table");var entryClass=Class.forName("learning.RelativeModel$Entry");var ctor=entryClass.getDeclaredConstructor(double.class,double.class);ctor.setAccessible(true);
        int shifted=0;
        for(long k:keys) {
            int family=RelativeFeatures.family(k);if(family!=1&&family!=2)continue;
            Object entry=table.get(k);double value=entry==null?0:(double)field(entry,"value"),exposure=entry==null?0:(double)field(entry,"exposure");
            // Every occupied tile has 4 - borders in-board directed-neighbour observations, including empty neighbours.
            double delta=family==2?1/256.0:-(4-(k&3))/256.0;
            table.put(k,ctor.newInstance(value+delta,exposure));shifted++;
        }
        double maximum=0;for(int i=0;i<boards.size();i++){double[] after=model.predict(boards.get(i));for(int a=0;a<4;a++)if(Double.isFinite(after[a]))maximum=Math.max(maximum,Math.abs(after[a]-before[i][a])*256);}
        if(maximum>1e-6)throw new AssertionError("Overlap identity failed: "+maximum);
        report.printf(Locale.ROOT,"Changed %d position/neighbour coefficients; maximum prediction change across all actions on 256 boards: %.12f points%n",shifted,maximum);
        report.println("Adding 1 point to every active directed-neighbour coefficient can be cancelled exactly by subtracting (4 - borders) points from each tile-position coefficient. Preview deltas cancel too. Coefficient attributions therefore are not unique.");
        report.println("Both directions of an occupied pair are intentional observations, not two fixed rewards. Shared-residual fitting can compensate for overlap; the identity proves attribution ambiguity, not automatically worse playing strength.");
    }
    private static void preview(RelativeModel model,List<byte[]> boards,PrintWriter report,Path output) throws Exception {
        int candidates=0,impossible=0,positive=0,gapZero=0;double mean=0;
        try(var csv=new PrintWriter(Files.newBufferedWriter(output.resolve("preview-cases.csv"),StandardOpenOption.CREATE_NEW))) {
            csv.println("sample,first,next,legal_probability,gap_exposure,preview_points,first_game_over_risk");
            for(int i=0;i<boards.size();i++)for(int action=0;action<4;action++)if((RelativeFeatures.legalMask(boards.get(i))&(1<<action))!=0) {
                var e=model.evaluate(boards.get(i),action);if(e.continuation()==null)continue;candidates++;
                var after=Board.fromCells(boards.get(i)).slide(Direction.at(action));double p=legalProbability(after,Direction.at(e.continuation().direction()));
                csv.printf(Locale.ROOT,"%d,%s,%s,%.8f,%.8f,%.6f,%d%n",i+1,Direction.at(action),Direction.at(e.continuation().direction()),p,e.continuation().gapExposure(),e.correction()*256,RelativeFeatures.terminalRisk(after.cells())*10);
                if(p<1e-12){impossible++;mean+=e.correction()*256;if(e.correction()>0)positive++;if(e.continuation().gapExposure()==0)gapZero++;}
            }
        }
        report.printf(Locale.ROOT,"Selected hypothetical continuations: %d; impossible after every actual spawn: %d; positive preview adjustment in %d; gap exposure zero in %d; mean adjustment on impossible continuations %.3f points%n",candidates,impossible,positive,gapZero,mean/Math.max(1,impossible));
        report.println("Gap occupancy measures intervening merge gaps only. It is not a measure of continuation legality. Enumeration here is diagnostic only, not added to the player or its training targets.");
    }
    private static double[] predict(RelativeModel model,byte[] cells,boolean feasibleOnly,Method dot,Method gate,double[] trust) throws Exception {
        if(!feasibleOnly)return model.predict(cells);double[] values=new double[4];Arrays.fill(values,Double.NEGATIVE_INFINITY);
        for(int action=0;action<4;action++)if((RelativeFeatures.legalMask(cells)&(1<<action))!=0) {
            var e=model.evaluate(cells,action);values[action]=e.total();if(e.facts().after().empty()!=1)continue;
            Board after=Board.fromCells(cells).slide(Direction.at(action));double best=Double.NEGATIVE_INFINITY;
            for(var next:e.facts().continuations())if(legalProbability(after,Direction.at(next.direction()))>1e-12) {
                double difference=(double)dot.invoke(model,(Object)next.end().keys())-e.boardValue();int g=(int)gate.invoke(null,e.facts(),next,difference);best=Math.max(best,trust[g]*difference);
            }
            values[action]=e.total()-e.correction()+(Double.isFinite(best)?best:0);
        }
        return values;
    }
    private static void screen(Learner learner,RelativeModel model,String mode,PrintWriter report,Path output) throws Exception {
        if(mode.contains("earlier")) {
            var earlier=(RelativeModel)field(Checkpoint.load(EARLIER).learner,"relative");System.arraycopy((double[])field(earlier,"trust"),0,(double[])field(model,"trust"),0,RelativeModel.GATES);
        }
        byte[] initial=bytes(learner);boolean feasible=mode.contains("feasible");double[] trust=(double[])field(model,"trust");
        var dot=RelativeModel.class.getDeclaredMethod("dot",long[].class);dot.setAccessible(true);
        var gate=RelativeModel.class.getDeclaredMethod("gate",RelativeFeatures.Action.class,RelativeFeatures.Continuation.class,double.class);gate.setAccessible(true);
        var seeds=new RandomSource(SEED);long sum=0;int low=0;
        try(var csv=new PrintWriter(Files.newBufferedWriter(output.resolve(mode+"-scores.csv"),StandardOpenOption.CREATE_NEW))) {
            csv.println("index,seed,score");
            for(int i=0;i<64;i++) {
                long seed=seeds.nextLong();var spawn=new RandomSource(seed);var choice=new RandomSource(seed^0x414354494f4eL);Board board=Board.start(spawn);
                while(!board.gameOver()) {
                    double[] values=predict(model,board.cells(),feasible,dot,gate,trust);double max=Arrays.stream(values).max().orElseThrow();int mask=0;for(int a=0;a<4;a++)if(values[a]==max)mask|=1<<a;
                    board=board.step(Direction.at(Learner.randomAction(mask,choice)),spawn);
                }
                sum+=board.score();if(board.score()<5000)low++;csv.println((i+1)+","+seed+","+board.score());
            }
        }
        if(!Arrays.equals(initial,bytes(learner)))throw new AssertionError("Frozen screen changed learner");
        report.printf(Locale.ROOT,"%s: 64 games, mean %.3f, below 5000 %d. Screening only; no training, no promotion based on this small reused-across-variants seed set.%n",mode,sum/64.0,low);
    }
    public static void main(String[] args) throws Exception {
        String mode=args[0];Path output=Path.of(args[1]);Files.createDirectories(output);
        var digest=MessageDigest.getInstance("SHA-256");byte[] hash=digest.digest(Files.readAllBytes(BASE));var learner=Checkpoint.load(BASE).learner;var model=(RelativeModel)field(learner,"relative");
        try(var report=new PrintWriter(Files.newBufferedWriter(output.resolve(mode+".txt"),StandardOpenOption.CREATE_NEW))) {
            if(mode.equals("scale"))scale(model,report);else if(mode.equals("overlap"))overlap(model,sample(),report);else if(mode.equals("preview"))preview(model,sample(),report,output);else screen(learner,model,mode,report,output);
            if(!Arrays.equals(hash,digest.digest(Files.readAllBytes(BASE))))throw new AssertionError("Source changed");report.println("Source checkpoint unchanged; no production changes.");
        }
        System.out.println(Files.readString(output.resolve(mode+".txt")));
    }
}
