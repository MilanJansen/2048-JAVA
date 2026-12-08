package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** V12 contract checks, synthetic predictor fixtures and a fixed-work microbenchmark. */
public final class RelativeChecks {
    private static int checks;
    private static void check(boolean ok,String message) { if(!ok)throw new AssertionError(message);checks++; }
    private static void near(double a,double b,String message) { check(Math.abs(a-b)<1e-7,message+": "+a+" / "+b); }
    private static byte[] bytes(RelativeModel model) throws Exception {
        var out=new ByteArrayOutputStream();model.write(new DataOutputStream(out));return out.toByteArray();
    }
    private static byte[] bytes(Learner learner) throws Exception {
        var out=new ByteArrayOutputStream();learner.write(new DataOutputStream(out));return out.toByteArray();
    }
    private static byte[] rotate(byte[] cells) { byte[] result=new byte[16];for(int i=0;i<16;i++)result[i%4*4+3-i/4]=cells[i];return result; }
    private static byte[] reflect(byte[] cells) { byte[] result=new byte[16];for(int i=0;i<16;i++)result[i/4*4+3-i%4]=cells[i];return result; }
    private static List<byte[]> boards() {
        List<byte[]> boards=new ArrayList<>();RandomSource rng=new RandomSource(98171);Board board=Board.start(rng);
        for(int n=0;n<400;n++) {
            if(board.gameOver()) board=Board.start(rng);
            boards.add(board.cells());board=board.step(Direction.at(Learner.randomAction(board.legalMask(),rng)),rng);
        }
        boards.add(Board.of(2,2,8,16,32,64,128,256,512,1024,2,4,8,16,32,64).cells());
        return boards;
    }
    /** Numerical fixture, not a trained agent: all patterns receive deterministic test coefficients. */
    private static RelativeModel fixture(List<byte[]> boards,RelativeFeatures.Cache cache) throws Exception {
        Set<Long> keys=new TreeSet<>();
        for(byte[] board:boards) for(int a=0;a<4;a++) if((RelativeFeatures.legalMask(board)&(1<<a))!=0) {
            var facts=cache.action(board,a,true);
            for(long key:facts.before().keys())keys.add(key);for(long key:facts.after().keys())keys.add(key);for(long key:facts.transition())keys.add(key);
            for(var next:facts.continuations())for(long key:next.end().keys())keys.add(key);
        }
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        out.writeInt(1);out.writeBoolean(true);out.writeLong(0);out.writeInt(keys.size());
        for(long key:keys) {out.writeLong(key);out.writeDouble(Math.floorMod(Long.hashCode(key)*31,103)/20.0-2);out.writeDouble(10);}
        for(int i=0;i<RelativeModel.GATES;i++) {out.writeDouble((i%9+1)/10.0);out.writeDouble(10);}
        return RelativeModel.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),cache);
    }
    public static int run(Path root) throws Exception {
        checks=0;List<byte[]> boards=boards();var cache=new RelativeFeatures.Cache();
        var model=fixture(boards,cache);byte[] unchanged=bytes(model);
        for(byte[] cells:boards) {
            var position=cache.position(cells);int legal=Board.fromCells(cells).legalMask();
            check(position.legal()==legal,"Fast legality agrees with game engine");
            check(Arrays.equals(position.keys(),cache.position(rotate(cells)).keys()),"Board vocabulary shares rotations");
            check(Arrays.equals(position.keys(),cache.position(reflect(cells)).keys()),"Board vocabulary shares reflections");
            byte[] doubled=cells.clone();for(int i=0;i<16;i++)if(doubled[i]>0)doubled[i]++;
            check(Arrays.equals(Arrays.stream(position.keys()).filter(k->RelativeFeatures.family(k)!=8).toArray(),
                    Arrays.stream(cache.position(doubled).keys()).filter(k->RelativeFeatures.family(k)!=8).toArray()),"Relative patterns share scale; only coarse stage may change");
            for(int a=0;a<4;a++)if((legal&(1<<a))!=0) {
                var e=model.evaluate(cells,a);double exactRisk=0;
                for(var spawn:Board.fromCells(cells).slide(Direction.at(a)).spawnOutcomes())if(spawn.board().gameOver())exactRisk+=spawn.probability();
                near(RelativeFeatures.terminalRisk(e.facts().after().cells())/10.0,exactRisk,"Analytic immediate risk agrees with exact spawn distribution");
                check(e.trust()>=0&&e.trust()<=1,"Trust is bounded");
                near(e.correction(),e.trust()*e.delta(),"Preview uses only the board difference");
                check(Math.abs(e.correction())<=Math.abs(e.delta())+1e-9,"Preview cannot amplify the board difference");
                var explanation=model.explain(Board.fromCells(cells),Direction.at(a));
                near(explanation.contributions().stream().mapToDouble(AdditiveModel.Contribution::points).sum(),e.total()*Learner.SCORE_SCALE,"Current reference, changes and preview explain the exact score once");
                near(model.predict(rotate(cells))[(a+1)%4],model.predict(cells)[a],"Selected preview shares rotation symmetry");
            }
        }
        check(Arrays.equals(unchanged,bytes(model)),"Predictions and explanations do not train or mutate model state");
        Board one=Board.of(64,32,0,0,16,0,0,0,0,0,0,0,0,0,0,0),two=Board.of(64,32,0,0,16,0,0,0,0,0,0,0,0,0,0,64);
        check(Arrays.stream(cache.position(one.cells()).keys()).anyMatch(k->k==RelativeFeatures.key(1,2)),"Unique maximum has explicit count one");
        check(Arrays.stream(cache.position(two.cells()).keys()).filter(k->k==RelativeFeatures.key(1,6)).count()==2,"Both tied maxima use count two");
        double gap=RelativeFeatures.gapExposure(Board.of(64,0,64,8,0,0,0,0,0,0,0,0,0,0,0,0).cells(),Direction.LEFT,13);
        near(gap,1/13.0,"Gap occupancy is the union of exposed spawn cells");
        var empty=new RelativeModel(cache,true);for(byte[] b:boards)for(double v:empty.predict(b))if(Double.isFinite(v))near(v,0,"Fresh board and preview values are neutral");
        // A shared constant cancels exactly from preview. It must never appear twice.
        var constantBytes=new ByteArrayOutputStream();var c=new DataOutputStream(constantBytes);
        c.writeInt(1);c.writeBoolean(true);c.writeLong(0);c.writeInt(1);c.writeLong(RelativeFeatures.key(0,0));c.writeDouble(200);c.writeDouble(0);
        for(int i=0;i<RelativeModel.GATES;i++){c.writeDouble(1);c.writeDouble(0);}
        var constant=RelativeModel.read(new DataInputStream(new ByteArrayInputStream(constantBytes.toByteArray())),cache);
        var ending=boards.get(boards.size()-1);int action=Direction.LEFT.ordinal();var end=constant.evaluate(ending,action);
        near(end.delta(),0,"An unchanged shared contribution cancels from the preview");near(end.total(),200,"A constant board value is counted once even at full preview trust");
        double before=end.total();constant.fit(new byte[][]{ending},new int[]{action},new double[]{4/Learner.SCORE_SCALE},null,null);
        check(constant.evaluate(ending,action).total()<before,"Real terminal reward lowers an overestimate without a fixed penalty");
        var target=new RelativeModel(cache,true);target.copyWeightsFrom(model);
        byte[][] batch=boards.subList(0,16).toArray(byte[][]::new);int[] actions=new int[16];double[] targets=new double[16];
        for(int i=0;i<16;i++){actions[i]=Integer.numberOfTrailingZeros(RelativeFeatures.legalMask(batch[i]));targets[i]=i%2==0?30:-20;}
        for(int update=0;update<3;update++)model.fit(batch,actions,targets,null,null);
        target.copyWeightsFrom(model);
        for(byte[] b:batch)check(Arrays.equals(model.predict(b),target.predict(b)),"Changed-table synchronization matches online predictions");
        check(!Arrays.equals(unchanged,bytes(model)),"Joint training changes numerical fixture");
        var zeroTrust=RelativeModel.read(new DataInputStream(new ByteArrayInputStream(bytes(model))),cache);
        var trustField=RelativeModel.class.getDeclaredField("trust");trustField.setAccessible(true);
        Arrays.fill((double[])trustField.get(zeroTrust),0);
        boolean exercised=false;
        for(byte[] b:boards) {
            int a=Integer.numberOfTrailingZeros(RelativeFeatures.legalMask(b));var e=zeroTrust.evaluate(b,a);
            if(Math.abs(e.delta())<1e-6)continue;
            double wanted=e.total()+Math.copySign(10,e.delta());
            zeroTrust.fit(new byte[][]{b},new int[]{a},new double[]{wanted},null,null);
            check(Arrays.stream((double[])trustField.get(zeroTrust)).anyMatch(t->t>0),"Trust can learn away from zero from the same combined residual");
            exercised=true;break;
        }
        check(exercised,"Trust-learning fixture contains a nonzero continuation difference");
        var snapshot=model.rankings("V12 test fixture");String first=snapshot.factors().get(0).entries().apply(0).get(2).condition();
        double value=snapshot.factors().get(0).entries().apply(0).get(2).points();
        model.fit(batch,actions,targets,null,null);near(snapshot.factors().get(0).entries().apply(0).get(2).points(),value,"Factor snapshot is detached from updates");
        check(first.equals("corner"),"Readable relative position is not tied to an absolute tile size");
        var trust=snapshot.factors().get(snapshot.factors().size()-1);check(trust.unit().equals("percentage points"),"Trust values have percentage units, not score units");
        Path report=root.resolve("v12-rankings.md");RankingReport.write(report,snapshot,"Numerical test fixture, not training results");
        check(Files.readString(report).contains("one relative-position term"),"V12 report explains its own coefficients");
        Learner learner=Learner.version13ForCompatibility(1891);check(learner.relativeLearning()&&!learner.observedReturnLearning(),"The v13 constructor uses relative learning with v11 replay");
        byte[] stored=bytes(learner);var loaded=Learner.read(new DataInputStream(new ByteArrayInputStream(stored)));
        check(Arrays.equals(stored,bytes(loaded)),"New learner payload round-trips exactly");
        return checks;
    }
    /** Standalone bounded benchmark: identical board list, fixed repeats, no training games. */
    public static void main(String[] args) throws Exception {
        var boards=boards();var cache=new RelativeFeatures.Cache();var next=fixture(boards,cache);
        Learner old=Checkpoint.load(Path.of(args[0])).learner;
        double checksum=0;
        for(int warm=0;warm<2;warm++)for(byte[] b:boards){for(double v:next.predict(b))if(Double.isFinite(v))checksum+=v;for(double v:old.predictions(Board.fromCells(b)))if(Double.isFinite(v))checksum+=v;}
        long start=System.nanoTime();for(int repeat=0;repeat<3;repeat++)for(byte[] b:boards)for(double v:old.predictions(Board.fromCells(b)))if(Double.isFinite(v))checksum+=v;
        double oldMs=(System.nanoTime()-start)/1e6;
        start=System.nanoTime();for(int repeat=0;repeat<3;repeat++)for(byte[] b:boards)for(double v:next.predict(b))if(Double.isFinite(v))checksum+=v;
        double newMs=(System.nanoTime()-start)/1e6;
        System.out.printf(Locale.ROOT,"Fixed %d board decisions: v11 %.1f ms; v12 fixture %.1f ms; ratio %.2f; checksum %.3f%n",boards.size()*3,oldMs,newMs,newMs/oldMs,checksum);
        old=Checkpoint.load(Path.of(args[0])).learner;
        next=RelativeModel.read(new DataInputStream(new ByteArrayInputStream(bytes(next))),new RelativeFeatures.Cache());
        start=System.nanoTime();for(byte[] b:boards)for(double v:old.predictions(Board.fromCells(b)))if(Double.isFinite(v))checksum+=v;
        oldMs=(System.nanoTime()-start)/1e6;
        start=System.nanoTime();for(byte[] b:boards)for(double v:next.predict(b))if(Double.isFinite(v))checksum+=v;
        newMs=(System.nanoTime()-start)/1e6;
        System.out.printf(Locale.ROOT,"Empty caches, %d board decisions: v11 %.1f ms; v12 fixture %.1f ms; ratio %.2f; checksum %.3f%n",boards.size(),oldMs,newMs,newMs/oldMs,checksum);
    }
}
