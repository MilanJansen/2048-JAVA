package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class ContextualNeighbourChecks {
    private static int checks;
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);checks++;}
    private static byte[] bytes(Learner learner) throws IOException {
        var bytes=new ByteArrayOutputStream();learner.write(new DataOutputStream(bytes));return bytes.toByteArray();
    }
    private static double weight(RelativeModel model,long key) throws Exception {
        var method=RelativeModel.class.getDeclaredMethod("weight",long.class);method.setAccessible(true);return (double)method.invoke(model,key);
    }
    private static void game(Learner learner,long seed,int game) {
        var rng=new RandomSource(seed);Board board=Board.start(rng);learner.beginEpisode();
        List<byte[]> boards=new ArrayList<>();List<Integer> actions=new ArrayList<>();List<Long> scores=new ArrayList<>();List<Boolean> exploration=new ArrayList<>();List<Double> predictions=new ArrayList<>();
        while(!board.gameOver()) {
            var d=learner.trainingDecision(board);boards.add(board.cells());actions.add(d.action());scores.add(board.score());exploration.add(d.exploratory());predictions.add(d.prediction());
            Board next=board.step(Direction.at(d.action()),rng);learner.observe(board,d.action(),next);board=next;
        }
        boolean[] random=new boolean[boards.size()];for(int i=0;i<random.length;i++)random[i]=exploration.get(i);
        learner.completeEpisode(boards.toArray(byte[][]::new),actions.stream().mapToInt(i->i).toArray(),scores.stream().mapToLong(i->i).toArray(),board.score(),game,random,predictions.stream().mapToDouble(i->i).toArray());
    }
    public static int run(Path root) throws Exception {
        checks=0;var cache=new RelativeFeatures.Cache();var original=new RelativeModel(cache,true);
        Board board=Board.of(64,32,0,0,16,0,0,0,0,0,0,0,0,0,0,0);byte[] cells=board.cells();int action=Direction.RIGHT.ordinal();
        original.fit(new byte[][]{cells},new int[]{action},new double[]{20},null,null);
        var contextualCache=new RelativeFeatures.Cache(true);var candidate=original.withContextualNeighbours(contextualCache);
        var rng=new RandomSource(72620);Board walk=Board.start(rng);
        for(int i=0;i<128;i++) {
            if(walk.gameOver())walk=Board.start(rng);byte[] b=walk.cells(),rotated=new byte[16];for(int j=0;j<16;j++)rotated[j%4*4+3-j/4]=b[j];
            check(Arrays.equals(original.predict(b),candidate.predict(b)),"Migration preserves every initial prediction exactly");
            check(cache.position(b).keys().length==contextualCache.position(b).keys().length,"Same active feature count");
            check(Arrays.equals(contextualCache.position(b).keys(),contextualCache.position(rotated).keys()),"Context shares rotation symmetry");
            int a=Integer.numberOfTrailingZeros(walk.legalMask());var explanation=candidate.explain(walk,Direction.at(a));
            check(Math.abs(explanation.points()-explanation.contributions().stream().mapToDouble(AdditiveModel.Contribution::points).sum())<1e-7,"Contextual explanation sums to prediction");
            walk=walk.step(Direction.at(Learner.randomAction(walk.legalMask(),rng)),rng);
        }
        candidate.setPreview(false);var facts=candidate.evaluate(cells,action).facts();
        int context=RelativeFeatures.neighbourContext(facts.after().empty(),facts.after().legal());
        long key=Arrays.stream(facts.after().keys()).filter(k->RelativeFeatures.family(k)==2).findFirst().orElseThrow();
        long legacy=RelativeFeatures.key(2,key&16383);double[] before=new double[8];for(int c=0;c<8;c++)before[c]=weight(candidate,RelativeFeatures.contextualNeighbourKey(legacy,c));
        candidate.fit(new byte[][]{cells},new int[]{action},new double[]{candidate.evaluate(cells,action).total()+20},null,null);
        for(int c=0;c<8;c++)check(c==context?weight(candidate,RelativeFeatures.contextualNeighbourKey(legacy,c))!=before[c]:weight(candidate,RelativeFeatures.contextualNeighbourKey(legacy,c))==before[c],"Neighbour updates affect only the active context");
        var target=new RelativeModel(contextualCache,false);target.copyWeightsFrom(candidate);
        check(Arrays.equals(candidate.predict(cells),target.predict(cells)),"Contextual target synchronization");
        candidate.fit(new byte[][]{cells},new int[]{action},new double[]{0},null,null);target.copyWeightsFrom(candidate);
        check(Arrays.equals(candidate.predict(cells),target.predict(cells)),"Incremental contextual target synchronization");
        check(RelativeFeatures.describe(key).contains("spaces after one spawn"),"Stored factor names expose actual context");
        var state=new TrainingState(18912,100,2);state.learner=Learner.version12ForCompatibility(18912);state.learner.useContextualNeighboursForExperiment();
        check(state.learner.learningMethod().contains("experimental contextual"),"Experimental models identify themselves");
        Path path=root.resolve("contextual.model");Checkpoint.save(path,state);var loaded=Checkpoint.load(path).learner;
        check(Arrays.equals(bytes(state.learner),bytes(loaded)),"Contextual full checkpoint round-trip");
        game(state.learner,913142,1);game(loaded,913142,1);
        check(Arrays.equals(bytes(state.learner),bytes(loaded)),"Contextual resumed training deterministic");
        var plain=Learner.version12ForCompatibility(1);check(!plain.learningMethod().contains("contextual"),"Legacy v12 remains unchanged");
        return checks;
    }
}
