package learning;

import game.*;
import training.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Bounded diagnosis only. Called by an instrumented Learner COPY compiled outside the app. */
public final class V12UpdateTrace {
    private record Saved(int game, int move, byte[] cells) {}
    private record Probe(byte[] cells, int action, long earned) {}
    private static final List<Probe> probes=new ArrayList<>();
    private static PrintWriter updatesOut;
    private static int batches;
    private static Object field(Object owner,String name) throws Exception {
        Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);
    }
    private static RelativeModel model(Learner learner) throws Exception {return (RelativeModel)field(learner,"relative");}
    private static double[] components(RelativeModel model,byte[] cells,int action) throws Exception {
        var e=model.evaluate(cells,action);double[] result=new double[13];
        Method sum=RelativeModel.class.getDeclaredMethod("familySum",long[].class,int.class);sum.setAccessible(true);
        for(int f=0;f<12;f++) result[f]=(double)sum.invoke(model,f<9?e.facts().after().keys():e.facts().transition(),f)*Learner.SCORE_SCALE;
        result[12]=e.correction()*Learner.SCORE_SCALE;
        double difference=Arrays.stream(result).sum()-e.total()*Learner.SCORE_SCALE;
        if(Math.abs(difference)>1e-6)throw new AssertionError("Contribution sum mismatch");
        return result;
    }
    private static double error(RelativeModel model) {
        double value=0;for(var p:probes)value+=model.evaluate(p.cells,p.action).total()*Learner.SCORE_SCALE-p.earned;
        return value/probes.size();
    }
    private static byte[] bytes(RelativeModel model) throws IOException {
        var bytes=new ByteArrayOutputStream();model.write(new DataOutputStream(bytes));return bytes.toByteArray();
    }
    private static RelativeModel copy(byte[] bytes,RelativeFeatures.Cache cache) throws IOException {
        return RelativeModel.read(new DataInputStream(new ByteArrayInputStream(bytes)),cache);
    }
    /** Keep targets, sample weights, exposure counts and normalization identical; neutralize one group's residuals. */
    static double fit(RelativeModel online,byte[][] boards,int[] actions,double[] targets,double[] importance,
                      double[] residuals,boolean[] terminals,EventReplay.Sample[] events) {
        try {
            double before=error(online);double[] onlyOngoing=targets.clone(),onlyEnding=targets.clone();
            int endings=0,eventEndings=0;double endingResidual=0,ongoingResidual=0;
            for(int i=0;i<boards.length;i++) {
                double prediction=online.evaluate(boards[i],actions[i]).total();
                if(terminals[i]) {onlyOngoing[i]=prediction;endings++;if(events[i]!=null)eventEndings++;endingResidual+=targets[i]-prediction;}
                else {onlyEnding[i]=prediction;ongoingResidual+=targets[i]-prediction;}
            }
            byte[] serialized=bytes(online);var cache=(RelativeFeatures.Cache)field(online,"cache");
            RelativeModel ongoing=copy(serialized,cache);ongoing.fit(boards,actions,onlyOngoing,importance,null);
            double ongoingChange=error(ongoing)-before;
            RelativeModel ending=copy(serialized,cache);ending.fit(boards,actions,onlyEnding,importance,null);
            double endingChange=error(ending)-before;
            double loss=online.fit(boards,actions,targets,importance,residuals),actualChange=error(online)-before;
            updatesOut.printf(Locale.ROOT,"%d,%d,%d,%d,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f%n",++batches,
                    boards.length,endings,eventEndings,endingResidual*256,ongoingResidual*256,before,
                    actualChange,ongoingChange,endingChange,actualChange-ongoingChange-endingChange);
            if(batches%32==0){updatesOut.flush();System.out.printf(Locale.ROOT,"Traced %d / 128 replay updates; terminal probe error %.1f%n",batches,error(online));System.out.flush();}
            return loss;
        } catch(Exception e) {throw new RuntimeException(e);}
    }
    public static void main(String[] args) throws Exception {
        Path run=Path.of(args[0]),output=Path.of(args[1]);
        if(Files.exists(output))throw new IOException("Choose a fresh analysis directory");Files.createDirectories(output);
        Path pathA=run.resolve("checkpoints/game-0003000.model"),pathB=run.resolve("checkpoints/game-0003100.model");
        var digest=MessageDigest.getInstance("SHA-256");byte[] hashA=digest.digest(Files.readAllBytes(pathA)),hashB=digest.digest(Files.readAllBytes(pathB));
        var stateA=Checkpoint.load(pathA);var stateB=Checkpoint.load(pathB);var a=model(stateA.learner);var b=model(stateB.learner);
        List<Saved> candidates=new ArrayList<>(),sample=new ArrayList<>();
        for(String line:Files.readAllLines(run.resolve("review-moves.csv"))) {
            int split=line.indexOf(",\"[");if(split<0)continue;
            String[] columns=line.substring(0,split).split(",");int game=Integer.parseInt(columns[0]);if(game<2500||game>3100)continue;
            String[] numbers=line.substring(split+3,line.length()-2).split(",\\s*");byte[] cells=new byte[16];
            for(int i=0;i<16;i++)cells[i]=Byte.parseByte(numbers[i]);candidates.add(new Saved(game,Integer.parseInt(columns[1]),cells));
        }
        int count=Math.min(256,candidates.size());for(int i=0;i<count;i++)sample.add(candidates.get(i*candidates.size()/count));
        int switches=0,riskUp=0,riskDown=0,previewFlips=0;double[] terminalDelta=new double[13];
        try(var choices=new PrintWriter(Files.newBufferedWriter(output.resolve("choices.csv")));
            var factors=new PrintWriter(Files.newBufferedWriter(output.resolve("choice-factors.csv")))) {
            choices.println("sample,source_game,source_move,action_3000,action_3100,old_preference_points,new_preference_points,old_action_risk,new_action_risk,preview_necessary_for_switch,board_exponents");
            factors.println("sample,factor,new_minus_old_at_3000,new_minus_old_at_3100,change_in_preference");
            for(int i=0;i<sample.size();i++) {
                var s=sample.get(i);int legal=RelativeFeatures.legalMask(s.cells),tie=Arrays.hashCode(s.cells);
                int old=Learner.best(a.predict(s.cells),legal,tie),next=Learner.best(b.predict(s.cells),legal,tie);
                for(int action=0;action<4;action++)if((legal&(1<<action))!=0&&RelativeFeatures.terminalRisk(a.evaluate(s.cells,action).facts().after().cells())==10) {
                    probes.add(new Probe(s.cells,action,Board.fromCells(s.cells).slide(Direction.at(action)).score()));
                    double[] x=components(a,s.cells,action),y=components(b,s.cells,action);
                    for(int f=0;f<13;f++)terminalDelta[f]+=y[f]-x[f];
                }
                if(old==next)continue;switches++;
                double[] ao=components(a,s.cells,old),an=components(a,s.cells,next),bo=components(b,s.cells,old),bn=components(b,s.cells,next);
                double oldPreference=Arrays.stream(ao).sum()-Arrays.stream(an).sum(),newPreference=Arrays.stream(bn).sum()-Arrays.stream(bo).sum();
                int oldRisk=RelativeFeatures.terminalRisk(b.evaluate(s.cells,old).facts().after().cells()),newRisk=RelativeFeatures.terminalRisk(b.evaluate(s.cells,next).facts().after().cells());
                if(newRisk>oldRisk)riskUp++;if(newRisk<oldRisk)riskDown++;
                boolean necessary=newPreference-(bn[12]-bo[12])<0;if(necessary)previewFlips++;
                choices.printf(Locale.ROOT,"%d,%d,%d,%s,%s,%.3f,%.3f,%d,%d,%s,\"%s\"%n",i+1,s.game,s.move,Direction.at(old),Direction.at(next),oldPreference,newPreference,oldRisk*10,newRisk*10,necessary,Arrays.toString(s.cells));
                for(int f=0;f<13;f++)factors.printf(Locale.ROOT,"%d,\"%s\",%.6f,%.6f,%.6f%n",i+1,f==12?"Preview adjustment":RelativeFeatures.NAMES[f],an[f]-ao[f],bn[f]-bo[f],(bn[f]-bo[f])-(an[f]-ao[f]));
            }
        }
        try(var summary=new PrintWriter(Files.newBufferedWriter(output.resolve("summary.txt")))) {
            summary.printf("Same %d saved highlights as prior audit; %d changed choices; immediate risk increased %d, decreased %d; new preference needs preview in %d cases.%n",count,switches,riskUp,riskDown,previewFlips);
            summary.printf(Locale.ROOT,"Same %d guaranteed-terminal candidate moves: error at 3000 %.3f, at 3100 %.3f%n",probes.size(),error(a),error(b));
            for(int f=0;f<13;f++)summary.printf(Locale.ROOT,"Terminal estimate change, %s: %+.3f%n",f==12?"Preview adjustment":RelativeFeatures.NAMES[f],terminalDelta[f]/probes.size());
            StableReplayBuffer replay=(StableReplayBuffer)field(stateA.learner,"stableReplay");
            for(String pool:new String[]{"recent","lifetime"}) {
                var entries=(StableReplayBuffer.Experience[])field(replay,pool);long total=0,ending=0;
                for(var e:entries)if(e!=null){total++;if(e.nextMask()==0)ending++;}
                summary.printf(Locale.ROOT,"Stored %s replay: %d / %d immediate endings (%.4f%%)%n",pool,ending,total,100.0*ending/total);
            }
            summary.println("Replay experiment: 128 actual production batch updates on one isolated checkpoint-3000 learner; existing replay only, no new games. Two independently reset per-batch counterfactuals neutralize either immediate-ending or other residuals. They do not advance the main trajectory. This diagnoses local interference, not the exact historical 3000-3100 training sequence.");
            double initial=error(a);long initialUpdates=a.updates();
            try(var writer=new PrintWriter(Files.newBufferedWriter(output.resolve("updates.csv")))) {
                updatesOut=writer;writer.println("batch,samples,immediate_endings,event_endings,ending_residual_sum,other_residual_sum,probe_error_before,actual_probe_change,other_only_probe_change,ending_only_probe_change,nonadditive_remainder");
                Method method=Arrays.stream(Learner.class.getDeclaredMethods()).filter(m->m.getName().equals("trainStableBatch")).findFirst().orElseThrow();method.setAccessible(true);
                for(int i=0;i<128;i++)method.invoke(stateA.learner,new Object[]{null});
            }
            if(batches!=128||a.updates()!=initialUpdates+128)throw new AssertionError("Incorrect update budget/instrumentation");
            summary.printf(Locale.ROOT,"Terminal probe mean error before %.3f; after %.3f; change %+.3f%n",initial,error(a),error(a)-initial);
            if(!Arrays.equals(hashA,digest.digest(Files.readAllBytes(pathA)))||!Arrays.equals(hashB,digest.digest(Files.readAllBytes(pathB))))throw new AssertionError("Source checkpoint changed");
            summary.println("Source checkpoint hashes unchanged; no production source or app build modified.");
        }
        System.out.println(Files.readString(output.resolve("summary.txt")));
    }
}
