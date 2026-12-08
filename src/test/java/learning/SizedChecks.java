package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** V13 numerical and physical contracts; no strength or training experiments. */
public final class SizedChecks {
    private static int checks;
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);checks++;}
    private static void near(double a,double b,String message){check(Math.abs(a-b)<1e-7,message+": "+a+" / "+b);}
    private static byte[] bytes(RelativeModel model) throws Exception {
        var bytes=new ByteArrayOutputStream();model.write(new DataOutputStream(bytes));return bytes.toByteArray();
    }
    private static RelativeModel fixture(Map<Long,Double> weights,double trust) throws Exception {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        out.writeInt(3);out.writeBoolean(true);out.writeLong(0);out.writeInt(weights.size());
        for(var entry:new TreeMap<>(weights).entrySet()){out.writeLong(entry.getKey());out.writeDouble(entry.getValue());out.writeDouble(0);}
        for(int i=0;i<RelativeModel.GATES*17;i++){out.writeDouble(trust);out.writeDouble(0);}
        return RelativeModel.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),new RelativeFeatures.Cache(3));
    }
    private static Map<Long,Double> inputs(RelativeFeatures.Position position) {
        Map<Long,Double> values=new TreeMap<>();for(int i=0;i<position.keys().length;i++)values.merge(position.keys()[i],position.amounts()[i],Double::sum);return values;
    }
    private static byte[] rotate(byte[] cells){byte[] rotated=new byte[16];for(int i=0;i<16;i++)rotated[i%4*4+3-i/4]=cells[i];return rotated;}
    private static byte[] reflect(byte[] cells){byte[] result=new byte[16];for(int i=0;i<16;i++)result[i/4*4+3-i%4]=cells[i];return result;}
    // Independent oracle uses the game engine's movement traces, rather than the preview's partner scanner.
    private static Set<Integer> pairs(Board board,Direction direction) {
        Map<Integer,Integer> first=new HashMap<>();Set<Integer> result=new HashSet<>();
        for(var motion:board.analyze(direction).tiles())if(motion.merged()) {
            Integer other=first.putIfAbsent(motion.to(),motion.from());
            if(other!=null)result.add(Math.min(other,motion.from())*16+Math.max(other,motion.from()));
        }
        return result;
    }
    private static void risks(Board board) {
        byte[] original=board.cells();var risks=SpawnPreview.inspect(original,true);double terminal=0;
        double[] illegal=new double[4],failed=new double[4];List<Set<Integer>> intended=new ArrayList<>();
        for(Direction d:Direction.values())intended.add(pairs(board,d));
        for(var outcome:board.spawnOutcomes()) {
            if(outcome.board().gameOver())terminal+=outcome.probability();
            for(Direction d:Direction.values()) {
                int a=d.ordinal();if((outcome.board().legalMask()&(1<<a))==0)illegal[a]+=outcome.probability();
                if(!pairs(outcome.board(),d).containsAll(intended.get(a)))failed[a]+=outcome.probability();
            }
        }
        near(risks.terminal(),terminal,"Exact terminal probability");
        for(int a=0;a<4;a++){near(risks.illegal()[a],illegal[a],"Exact slide failure probability");near(risks.mergeFailure()[a],failed[a],"Exact original-pair disruption probability");}
        check(Arrays.equals(original,board.cells()),"Risk checks do not mutate the game");
    }
    public static int run(Path root) throws Exception {
        checks=0;var cache=new RelativeFeatures.Cache(3);
        byte[] small={0,0,0,1,0,0,0,0,9,0,9,0,6,0,6,0},large=small.clone();
        for(int i=0;i<16;i++)if(large[i]>0)large[i]++;
        var a=cache.action(small,0,true);var b=cache.action(large,0,true);
        var ai=inputs(a.after());var bi=inputs(b.after());check(ai.keySet().equals(bi.keySet()),"Scale shares coefficient keys, never per-value factors");
        for(long key:ai.keySet())near(bi.get(key),ai.get(key)*(SizedFeatures.sized(key)||RelativeFeatures.family(key)==8?2:1),"Numeric size doubles; relative observations stay shared");
        long corner=RelativeFeatures.key(1,6);var size=fixture(Map.of(corner|SizedFeatures.SIZE,1.0),0);
        near(size.predict(small)[0],2,"512-point corner contribution in 256-point units");near(size.predict(large)[0],4,"1024-point corner contribution shares slope");
        var base=fixture(Map.of(corner,1.0),0);near(base.predict(small)[0],base.predict(large)[0],"Base effect need not scale");
        var negative=fixture(Map.of(corner|SizedFeatures.SIZE,-1.0),0);near(negative.predict(large)[0],-4,"Larger tiles can receive a learned negative effect");
        byte[] interior=Board.of(0,0,0,0,0,64,0,0,0,0,0,0,0,0,0,0).cells();
        check(Arrays.stream(cache.position(interior).keys()).noneMatch(k->RelativeFeatures.family(k)==1),"Interior position is fixed zero reference");
        var adjacent=cache.position(Board.of(0,0,0,0,0,64,32,0,0,0,0,0,0,0,0,0).cells());
        check(Arrays.stream(adjacent.keys()).filter(k->RelativeFeatures.family(k)==2&&!SizedFeatures.sized(k)&&(k&63)!=0).count()==1,"Occupied neighbour pair counted once");
        check(Arrays.stream(adjacent.keys()).noneMatch(k->RelativeFeatures.family(k)==12),"Both-interior pair-position reference is omitted");
        var tied=cache.position(Board.of(64,64,0,0,0,0,0,0,0,0,0,0,0,0,0,0).cells());
        check(Arrays.stream(tied.keys()).noneMatch(k->RelativeFeatures.family(k)==4),"Adjacent equal pairs do not also enter separated-pair family");
        var sorted=cache.position(Board.of(64,32,16,8,0,0,0,0,0,0,0,0,0,0,0,0).cells());
        long sortedLine=(SizedFeatures.line(new int[]{1,2,3,4})<<1)|1;
        check(Arrays.stream(sorted.keys()).noneMatch(k->SizedFeatures.plain(k)==RelativeFeatures.key(5,sortedLine)),"Sorted line reference has no trainable coefficient");
        var random=new RandomSource(172617);List<byte[]> boards=new ArrayList<>();boards.add(small);boards.add(large);
        for(int n=0;n<48;n++) {
            byte[] cells=new byte[16];for(int i=0;i<16;i++)cells[i]=(byte)(random.nextInt(5)==0?0:1+random.nextInt(11));
            boards.add(cells);risks(Board.fromCells(cells));
        }
        Board stolen=Board.of(0,2,2,8,0,0,0,0,0,0,0,0,0,0,0,0);
        near(RelativeFeatures.gapExposure(stolen.cells(),Direction.LEFT,13),0,"Leading spawn is outside merge gaps");
        check(SpawnPreview.inspect(stolen.cells(),true).mergeFailure()[3]>0,"Leading equal spawn can steal an original planned merge");risks(stolen);
        Board full=Board.of(2,2,8,16,32,64,128,256,512,1024,2,4,8,16,32,64);boards.add(full.cells());
        var terminal=cache.action(full.cells(),3,true);check(terminal.continuations().length==0,"All impossible second moves excluded after a fatal spawn");
        risks(Board.fromCells(terminal.after().cells()));
        var neutral=new RelativeModel(cache,true);Set<Long> keys=new TreeSet<>();
        for(byte[] cells:boards) {
            check(inputs(cache.position(cells)).equals(inputs(cache.position(rotate(cells)))),"Weighted geometry shares rotations");
            check(inputs(cache.position(cells)).equals(inputs(cache.position(reflect(cells)))),"Weighted geometry shares reflections");
            for(int action=0;action<4;action++)if((RelativeFeatures.legalMask(cells)&(1<<action))!=0) {
                near(neutral.predict(cells)[action],0,"Fresh values remain neutral despite exact scale and risk");
                var facts=cache.action(cells,action,true);
                for(long key:facts.before().keys())keys.add(key);for(long key:facts.after().keys())keys.add(key);for(long key:facts.transition())keys.add(key);
                for(var next:facts.continuations()) {
                    for(long key:next.end().keys())keys.add(key);
                    check(next.illegalProbability()<1,"Every selected preview can physically occur");
                }
            }
        }
        Map<Long,Double> weights=new TreeMap<>();for(long key:keys)weights.put(key,Math.floorMod(Long.hashCode(key),37)/16.0-1);
        var model=fixture(weights,.4);byte[] original=bytes(model);
        for(byte[] cells:boards)for(int action=0;action<4;action++)if((RelativeFeatures.legalMask(cells)&(1<<action))!=0) {
            var e=model.explain(Board.fromCells(cells),Direction.at(action));
            near(e.points(),e.contributions().stream().mapToDouble(AdditiveModel.Contribution::points).sum(),"Explanation counts base, size, combinations and preview exactly once");
            near(model.predict(cells)[action],model.predict(rotate(cells))[(action+1)%4],"Complete weighted preview is rotationally invariant");
        }
        check(Arrays.equals(original,bytes(model)),"Inference leaves learned state unchanged");
        var target=new RelativeModel(cache,true);target.copyWeightsFrom(model);
        byte[][] batch={small,large,full.cells()};int[] actions={0,0,3};double[] targets={20,40,4/Learner.SCORE_SCALE};
        var constant=fixture(Map.of(RelativeFeatures.key(0,0),100.0),1);
        near(constant.predict(small)[0],100,"Constant is not doubled by preview");near(constant.predict(full.cells())[3],100,"No programmed terminal penalty");
        constant.fit(new byte[][]{full.cells()},new int[]{3},new double[]{4/Learner.SCORE_SCALE},null,null);
        check(constant.predict(full.cells())[3]<100,"Observed terminal score teaches downward correction");
        for(int update=0;update<3;update++) {
            double[] before=new double[batch.length];for(int i=0;i<batch.length;i++)before[i]=model.predict(batch[i])[actions[i]];
            model.fit(batch,actions,targets,null,null);target.copyWeightsFrom(model);
            for(int i=0;i<batch.length;i++) {
                check(Arrays.equals(model.predict(batch[i]),target.predict(batch[i])),"Incremental target copy includes sized coefficients and risk trust");
                check(Math.abs(model.predict(batch[i])[actions[i]]-before[i])<=8+1e-7,"Whole-prediction update bound includes numeric input magnitudes");
            }
        }
        var loaded=RelativeModel.read(new DataInputStream(new ByteArrayInputStream(bytes(model))),new RelativeFeatures.Cache());
        check(Arrays.equals(bytes(model),bytes(loaded)),"V13 weights, exposures and trust round-trip exactly");
        model.fit(batch,actions,targets,null,null);loaded.fit(batch,actions,targets,null,null);
        check(Arrays.equals(bytes(model),bytes(loaded)),"Resumed numerical learning is deterministic");
        var catalog=model.rankings("V13 numerical regression fixture");double snapshot=catalog.factors().get(0).entries().apply(1).get(2).points();
        model.fit(batch,actions,targets,null,null);near(catalog.factors().get(0).entries().apply(1).get(2).points(),snapshot,"Human overview is a detached snapshot");
        check(catalog.factors().get(1).unit().contains("per 256"),"Size coefficients have explicit multiplier units");
        Path report=root.resolve("v13-rankings.md");RankingReport.write(report,catalog,"Synthetic regression fixture; not trained results");
        check(Files.readString(report).contains("two numbers per relationship"),"Export explains V13 coefficients");
        var state=new TrainingState(42,100,2);check(state.learner.onlineLearning(),"New runs default to V14");state.learner=Learner.version13ForCompatibility(42);check(state.learner.sizeAwareLearning(),"The v13 constructor keeps V13");
        Path checkpoint=root.resolve("v13.model");Checkpoint.save(checkpoint,state);
        check(Checkpoint.load(checkpoint).learner.sizeAwareLearning(),"Full checkpoint restores V13");
        var old=new TrainingState(42,100,2);old.learner=Learner.version12ForCompatibility(42);Path legacy=root.resolve("v12-preserved.model");Checkpoint.save(legacy,old);
        check(!Checkpoint.load(legacy).learner.sizeAwareLearning(),"Resumed V12 keeps its original vocabulary");
        return checks;
    }
}
