package learning;

import game.*;
import training.*;
import java.nio.file.*;
import java.util.*;

/** Read-only saved-checkpoint analysis: no training, games or checkpoint writes. */
public final class V13SavedRunAudit {
    record Move(byte[] cells,int action) {}
    public static void main(String[] args) throws Exception {
        Path run=Path.of(args[0]);List<Move> sample=new ArrayList<>();
        for(String line:Files.readAllLines(run.resolve("review-moves.csv"))) {
            int split=line.indexOf(",\"[");if(split<0)continue;
            String[] fields=line.substring(0,split).split(",");int game=Integer.parseInt(fields[0]);if(game<640||game>680)continue;
            String[] values=line.substring(split+3,line.length()-2).split(",\\s*");byte[] cells=new byte[16];
            for(int i=0;i<16;i++)cells[i]=Byte.parseByte(values[i]);
            sample.add(new Move(cells,Direction.valueOf(fields[2]).ordinal()));
        }
        var modelField=Learner.class.getDeclaredField("relative");modelField.setAccessible(true);
        var weight=RelativeModel.class.getDeclaredMethod("weight",long.class);weight.setAccessible(true);
        System.out.println("Fixed sample: "+sample.size()+" saved chosen-move highlights, games 640–680; not representative of all positions.");
        double[][] first=null;
        for(int game:new int[]{500,600,700,800,1000}) {
            var state=Checkpoint.load(run.resolve("checkpoints").resolve(String.format(Locale.ROOT,"game-%07d.model",game)));
            var model=(RelativeModel)modelField.get(state.learner);if(!model.sizeAware())throw new IllegalArgumentException("Expected V13");
            var readings=state.learner.scoreAccuracy();int n=readings.size();
            System.out.printf(Locale.ROOT,"game=%d, observed NONE games=%d, opening=%.1f, actual=%.1f, ending=%.1f, final_reward=%.1f, bias=%.1f%n",game,n,
                    readings.stream().mapToDouble(Learner.ScoreAccuracy::openingPrediction).average().orElse(Double.NaN),
                    readings.stream().mapToDouble(Learner.ScoreAccuracy::finalScore).average().orElse(Double.NaN),
                    readings.stream().mapToDouble(Learner.ScoreAccuracy::endingPrediction).average().orElse(Double.NaN),
                    readings.stream().mapToDouble(Learner.ScoreAccuracy::endingReward).average().orElse(Double.NaN),
                    readings.stream().mapToDouble(r->r.prediction()-r.actual()).average().orElse(Double.NaN));
            double[][] families=new double[13][2];double total=0,preview=0,trust=0,terminal=0,nonterminal=0;int ends=0;
            for(var move:sample) {
                var e=model.evaluate(move.cells,move.action);total+=e.total();preview+=e.correction();trust+=e.trust();
                var p=e.facts().after();
                for(int i=0;i<p.keys().length;i++) {
                    long key=p.keys()[i];families[RelativeFeatures.family(key)][SizedFeatures.sized(key)?1:0]+=(double)weight.invoke(model,key)*p.amounts()[i];
                }
                for(int i=0;i<e.facts().transition().length;i++) {
                    long key=e.facts().transition()[i];families[RelativeFeatures.family(key)][0]+=(double)weight.invoke(model,key)*e.facts().amounts()[i];
                }
                if(RelativeFeatures.terminalRisk(p.cells())==10){ends++;terminal+=e.total()*Learner.SCORE_SCALE-Board.fromCells(move.cells).slide(Direction.at(move.action)).score();}
                else nonterminal+=e.total()*Learner.SCORE_SCALE;
            }
            double factor=Learner.SCORE_SCALE/sample.size();
            System.out.printf(Locale.ROOT,"fixed sample: prediction=%.1f, preview=%.1f, trust=%.1f%%, guaranteed endings=%d, ending_overprediction=%.1f%n",total*factor,preview*factor,trust*100/sample.size(),ends,terminal/Math.max(1,ends));
            for(int family=0;family<families.length;family++) {
                for(int component=0;component<2;component++)families[family][component]*=factor;
                System.out.printf(Locale.ROOT,"  %s: base/numeric=%+.1f size=%+.1f change_since_500=%+.1f%n",SizedFeatures.NAMES[family],families[family][0],families[family][1],
                        first==null?0:families[family][0]+families[family][1]-first[family][0]-first[family][1]);
            }
            if(first==null)first=families;
        }
    }
}
