package learning;

import game.*;
import training.*;
import java.nio.file.*;
import java.util.*;

/** Read-only historical audit: no games, replay updates, or checkpoint writes. */
public final class V12WindowAudit {
    private record Saved(int game, byte[] cells) {}
    public static void main(String[] args) throws Exception {
        Path run=Path.of(args[0]);List<Saved> candidates=new ArrayList<>();
        for(String line:Files.readAllLines(run.resolve("review-moves.csv"))) {
            int split=line.indexOf(",\"[");if(split<0)continue;
            int game=Integer.parseInt(line.substring(0,line.indexOf(',')));if(game<2500||game>3100)continue;
            String[] numbers=line.substring(split+3,line.length()-2).split(",\\s*");byte[] cells=new byte[16];
            for(int i=0;i<16;i++)cells[i]=Byte.parseByte(numbers[i]);
            candidates.add(new Saved(game,cells));
        }
        List<Saved> sample=new ArrayList<>();for(int i=0;i<256&&i<candidates.size();i++)sample.add(candidates.get(i*candidates.size()/Math.min(256,candidates.size())));
        System.out.println("Shared diagnostic sample: "+sample.size()+" saved review highlights, games 2500–3100. Selected highlights are not an unbiased sample of all moves.");
        System.out.println("game,eval_mean,opening_prediction,none_actual,ending_prediction,ending_reward,preview_trust_pct,preview_correction,preview_changes_choice_pct,corner_unique_delta,corner_tied_delta,risk100_delta,learned_parameters");
        int[] previous=null;
        var field=Learner.class.getDeclaredField("relative");field.setAccessible(true);
        for(int game:new int[]{2600,2700,2800,2900,3000,3100,3200}) {
            var state=Checkpoint.load(run.resolve("checkpoints").resolve(String.format(Locale.ROOT,"game-%07d.model",game)));
            RelativeModel model=(RelativeModel)field.get(state.learner);
            double opening=0,actual=0,ending=0,reward=0;var readings=state.learner.scoreAccuracy();
            for(var r:readings) {opening+=r.openingPrediction();actual+=r.finalScore();ending+=r.endingPrediction();reward+=r.endingReward();}
            int n=Math.max(1,readings.size());double confidence=0,correction=0,terminalError=0;int changes=0,between=0,terminalMoves=0,terminalChosen=0,dominated=0;int[] actions=new int[sample.size()];
            for(int i=0;i<sample.size();i++) {
                var cells=sample.get(i).cells;int legal=RelativeFeatures.legalMask(cells);var predicted=model.predict(cells);
                int chosen=Learner.best(predicted,legal,Arrays.hashCode(cells));actions[i]=chosen;
                var e=model.evaluate(cells,chosen);confidence+=e.trust();correction+=e.correction()*Learner.SCORE_SCALE;
                for(int a=0;a<4;a++)if((legal&(1<<a))!=0) {
                    var candidate=model.evaluate(cells,a);
                    if(RelativeFeatures.terminalRisk(candidate.facts().after().cells())!=10)continue;
                    long earned=Board.fromCells(cells).slide(Direction.at(a)).score();
                    terminalMoves++;terminalError+=candidate.total()*Learner.SCORE_SCALE-earned;
                    if(a==chosen) {
                        terminalChosen++;
                        for(int b=0;b<4;b++)if((legal&(1<<b))!=0&&Board.fromCells(cells).slide(Direction.at(b)).score()>earned) {dominated++;break;}
                    }
                }
                if(previous!=null&&previous[i]!=chosen)between++;
                model.setPreview(false);double[] plain=model.predict(cells);model.setPreview(true);
                if(plain[chosen]<Arrays.stream(plain).max().orElseThrow())changes++;
            }
            var factors=model.rankings(state.learner.learningMethod()).factors();var unique=factors.get(0).entries().apply(0);var tied=factors.get(0).entries().apply(1);
            var risks=factors.get(2).entries().apply(0);
            System.out.printf(Locale.ROOT,"%d,%.1f,%.1f,%.1f,%.1f,%.1f,%.2f,%.1f,%.2f,%.1f,%.1f,%.1f,%d%n",game,
                    state.evaluations.get(state.evaluations.size()-1).mean(),opening/n,actual/n,ending/n,reward/n,
                    100*confidence/sample.size(),correction/sample.size(),100.0*changes/sample.size(),
                    unique.get(2).points()-unique.get(1).points(),tied.get(2).points()-tied.get(1).points(),risks.get(3).points()-risks.get(0).points(),model.parameters());
            if(previous!=null)System.out.printf(Locale.ROOT,"Adjacent checkpoint choice changes on this sample: %.2f%%%n",100.0*between/sample.size());
            System.out.printf(Locale.ROOT,"Guaranteed-terminal candidates: %d; mean prediction error %+.1f; selected %d times; %d selections earn less than another legal slide already guarantees%n",terminalMoves,terminalError/Math.max(1,terminalMoves),terminalChosen,dominated);
            previous=actions;
        }
    }
}
