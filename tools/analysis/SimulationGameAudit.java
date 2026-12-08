package analysis;

import game.*;
import learning.*;
import training.*;
import java.nio.file.*;
import java.util.*;

/** Reproduce one frozen GUI simulation; never trains or writes checkpoints. */
public final class SimulationGameAudit {
    record Step(Board board,int action,Board next,long spawnState,long actionState) {}
    static boolean corner(int i){return (i/4==0||i/4==3)&&(i%4==0||i%4==3);}
    static boolean dislodges(Board board,int action) {
        long max=board.maxTile();
        for(var motion:board.analyze(Direction.at(action)).tiles())if(motion.value()==max&&corner(motion.from())&&!corner(motion.to()))return true;
        return false;
    }
    static String grid(Board board) {
        StringJoiner rows=new StringJoiner(" / ");
        for(int r=0;r<4;r++){StringJoiner cells=new StringJoiner(" ");for(int c=0;c<4;c++)cells.add(Long.toString(board.tile(r,c)));rows.add(cells.toString());}return rows.toString();
    }
    static double fatal(Board after) {return after.spawnOutcomes().stream().filter(s->s.board().gameOver()).mapToDouble(Board.SpawnOutcome::probability).sum();}
    public static void main(String[] args) throws Exception {
        Path checkpoint=Path.of(args[0]);long seed=Long.parseLong(args[1]);var state=Checkpoint.load(checkpoint);var model=state.learner;
        var spawn=new RandomSource(seed);var actions=new RandomSource(seed^91);Board board=Board.start(spawn);List<Step> steps=new ArrayList<>();
        while(!board.gameOver()) {
            long spawnState=spawn.state(),actionState=actions.state();int action=model.action(board,actions);
            Board next=board.step(Direction.at(action),spawn);steps.add(new Step(board,action,next,spawnState,actionState));board=next;
        }
        System.out.printf(Locale.ROOT,"model=%s; seed=%d; score=%d; max=%d; moves=%d%nfinal=%s%n",checkpoint,seed,board.score(),board.maxTile(),steps.size(),grid(board));
        for(int i=Math.max(0,steps.size()-120);i<steps.size();i++) {
            Step s=steps.get(i);boolean lost=dislodges(s.board,s.action);
            if(args.length>2||!lost&&i<steps.size()-24)continue;
            System.out.printf(Locale.ROOT,"move=%d chosen=%s score_before=%d max=%d dislodges=%s before=%s after_spawn=%s%n",i+1,Direction.at(s.action),s.board.score(),s.board.maxTile(),lost,grid(s.board),grid(s.next));
            double[] values=model.predictions(s.board);
            for(Direction d:Direction.values())if((s.board.legalMask()&(1<<d.ordinal()))!=0)
                System.out.printf(Locale.ROOT,"  %s estimate=%.1f earned=%d dislodges=%s immediate_fatal=%.3f%n",d,values[d.ordinal()],s.board.slide(d).score()-s.board.score(),dislodges(s.board,d.ordinal()),fatal(s.board.slide(d)));
        }
        if(args.length>2) {
          for(String requested:args[2].split(",")) {
            int index=Integer.parseInt(requested)-1;Step s=steps.get(index);System.out.println("DETAIL move "+(index+1)+" board="+grid(s.board));
            for(Direction d:Direction.values())if(d.ordinal()!=s.action&&(s.board.legalMask()&(1<<d.ordinal()))!=0) {
                var comparison=MoveExplanation.compare(model,s.board,Direction.at(s.action),d);
                System.out.printf(Locale.ROOT,"%s versus %s: advantage=%.1f%n",Direction.at(s.action),d,comparison.chosenEstimate()-comparison.alternativeEstimate());
                comparison.reasons().stream().sorted(Comparator.comparingDouble((MoveExplanation.Reason r)->Math.abs(r.advantage())).reversed()).limit(16)
                        .forEach(r->System.out.printf(Locale.ROOT,"  %+.1f %s | chosen: %s | alternative: %s%n",r.advantage(),r.name(),r.chosenFact(),r.alternativeFact()));
            }
            // One bounded diagnostic at the earlier voluntary departure, using the frozen player's continuation.
            if(index+1==1876) for(Direction d:Direction.values())if((s.board.legalMask()&(1<<d.ordinal()))!=0) {
                long[] returns=new long[32];int[] lengths=new int[32];
                for(int trial=0;trial<returns.length;trial++) {
                    var branchSpawn=new RandomSource(8276100+trial);var branchActions=new RandomSource((8276100+trial)^91);
                    Board branch=s.board.step(d,branchSpawn);int count=1;
                    while(!branch.gameOver()&&count<3000){branch=branch.step(Direction.at(model.action(branch,branchActions)),branchSpawn);count++;}
                    if(!branch.gameOver())throw new IllegalStateException("Bounded branch limit reached");
                    returns[trial]=branch.score()-s.board.score();lengths[trial]=count;
                }
                double mean=Arrays.stream(returns).average().orElse(0),squared=0;for(long r:returns)squared+=(r-mean)*(r-mean);
                System.out.printf(Locale.ROOT,"FROZEN_BRANCH %s n=32 remaining_mean=%.1f approx_margin=%.1f min=%d max=%d mean_moves=%.1f%n",d,mean,2.04*Math.sqrt(squared/31/32),Arrays.stream(returns).min().orElse(0),Arrays.stream(returns).max().orElse(0),Arrays.stream(lengths).average().orElse(0));
            }
          }
        }
    }
}
