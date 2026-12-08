package learning;

import game.*;
import training.RankingReport;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Compare the published coefficients with the predictor and preserve training state. */
public final class RankingChecks {
    private static int checks;
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); checks++; }
    private static void near(double a,double b,String message) { check(Math.abs(a-b)<1e-8,message); }
    private static RankingCatalog.Factor find(List<RankingCatalog.Factor> factors,String name) {
        return factors.stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
    }
    private static double contribution(List<AdditiveModel.Contribution> rows,String name) {
        return rows.stream().filter(r -> r.name().equals(name)).findFirst().orElseThrow().points();
    }
    private static byte[] bytes(Learner learner) throws Exception {
        var bytes=new ByteArrayOutputStream(); learner.write(new DataOutputStream(bytes)); return bytes.toByteArray();
    }
    public static int run(Path root) throws Exception {
        checks=0;
        Board board=Board.of(512,256,64,4,32,16,8,4,2,4,0,2,0,2,0,0);
        AdditiveModel additive=new AdditiveModel(); RelationalModel relations=new RelationalModel();
        PreviewModel preview=new PreviewModel(new PreviewModel.Cache());
        for(int i=0;i<5;i++) additive.fitContextual(new byte[][]{board.cells(),board.cells()},new int[]{0,2},new double[]{20,-10},relations,null,preview,null);
        List<RankingCatalog.Factor> factors=new ArrayList<>(); relations.appendRankings(factors); additive.appendRankings(factors,true); preview.appendRankings(factors);
        var position=find(factors,"Largest tile: corner, edge or interior").entries().apply(8);
        var up=relations.explain(board,Direction.UP); var down=relations.explain(board,Direction.DOWN);
        near(position.get(2).points(),contribution(up,"Resulting tile value and borders from r1c1"),"Corner summary matches both position terms");
        near(position.get(1).points(),contribution(down,"Resulting tile value and borders from r1c1"),"Edge summary matches both position terms");
        var movement=find(factors,"Largest tile: stay in a corner or move away").entries().apply(0);
        near(movement.get(0).points(),contribution(up,"Position change of tile from r1c1"),"Stationary summary matches predictor");
        near(movement.get(1).points(),contribution(down,"Position change of tile from r1c1"),"Movement summary preserves destination and distance");
        check(factors.stream().filter(f -> f.group().equals("Detailed relationship tables")).mapToInt(f -> f.entries().apply(0).size()).sum()==relations.parameters(),"All relationship entries are accessible");
        for(Direction direction:Direction.values()) {
            var facts=additive.facts(board.cells(),direction.ordinal()); var explained=additive.explain(board,direction).contributions();
            for(int i=0;i<BoardFacts.DEFINITIONS.size();i++) {
                var d=BoardFacts.DEFINITIONS.get(i); var rows=find(factors,d.name()).entries().apply(0);
                double x=Math.max(0,Math.min(d.maximum(),facts.values()[i]*d.scale())); int lo=(int)x,hi=(int)Math.ceil(x);
                near(rows.get(lo).points()*(1-(x-lo))+rows.get(hi).points()*(x-lo),contribution(explained,d.name()),"Curve knots reproduce interpolated contributions");
            }
            for(var interaction:BoardFacts.INTERACTIONS) {
                var f=find(factors,interaction.name()); var xd=BoardFacts.DEFINITIONS.get(interaction.first()); var yd=BoardFacts.DEFINITIONS.get(interaction.second());
                double x=Math.max(0,Math.min(xd.maximum(),facts.values()[interaction.first()]*xd.scale()));
                double y=Math.max(0,Math.min(yd.maximum(),facts.values()[interaction.second()]*yd.scale()));
                int x0=(int)x,x1=(int)Math.ceil(x),y0=(int)y,y1=(int)Math.ceil(y); double dx=x-x0,dy=y-y0;
                double expected=f.entries().apply(y0).get(x0).points()*(1-dx)*(1-dy)+f.entries().apply(y0).get(x1).points()*dx*(1-dy)
                        +f.entries().apply(y1).get(x0).points()*(1-dx)*dy+f.entries().apply(y1).get(x1).points()*dx*dy;
                near(expected,contribution(explained,interaction.name()),"Interaction contexts preserve both coordinates");
            }
        }
        Learner learner=Learner.version8ForCompatibility(318); byte[] original=bytes(learner); var snapshot=learner.rankings();
        for(var f:snapshot.factors()) for(int c=0;c<f.contexts().size();c++) for(var e:f.entries().apply(c)) {
            near(e.points(),0,"Untrained rankings remain neutral"); check(e.exposure()==0,"No recorded support before training");
        }
        check(Arrays.equals(original,bytes(learner)),"Browsing preserves weights, optimizer, replay and RNGs");
        learner.completeEpisode(new byte[][]{board.cells()},new int[]{0},new long[]{0},4,1);
        near(find(snapshot.factors(),"Shared starting estimate").entries().apply(0).get(0).points(),0,"Snapshot detached from later updates");
        check(find(learner.rankings().factors(),"Shared starting estimate").entries().apply(0).get(0).points()!=0,"New capture reflects updates");
        check(new Learner(1,Learner.Kind.NEURAL).rankings().factors().isEmpty(),"Neural models do not invent named factors");
        Path report=root.resolve("rankings.md"); original=bytes(learner);
        RankingReport.write(report,learner.rankings(),"Read-only fixture"); String text=Files.readString(report);
        check(text.contains("Largest tile: corner")&&text.contains("Update exposure")&&text.contains("Factor catalogue"),"Readable export includes meaning and coverage");
        check(Arrays.equals(original,bytes(learner)),"Export preserves learner state");
        boolean existing=false,model=false;
        try { RankingReport.write(report,snapshot,"overwrite"); } catch(FileAlreadyExistsException expected) { existing=true; }
        try { RankingReport.write(root.resolve("protected.model"),snapshot,"model"); } catch(IOException expected) { model=true; }
        check(existing&&model&&text.equals(Files.readString(report)),"Export protects existing files and model paths");
        return checks;
    }
}
