package learning;

import game.Direction;
import java.util.Arrays;

/** Exact one-spawn physical risks; no board ranking, search, rewards or RNG access. */
final class SpawnPreview {
    record Risks(double terminal,double[] illegal,double[] mergeFailure) {}
    private static int index(int direction,int line,int offset) {
        return switch(Direction.at(direction)) {
            case LEFT -> line*4+offset; case RIGHT -> line*4+3-offset;
            case UP -> offset*4+line; case DOWN -> (3-offset)*4+line;
        };
    }
    static Risks inspect(byte[] cells,boolean preview) {
        int empty=0;for(byte c:cells)if(c==0)empty++;
        double[] illegal=new double[4],failure=new double[4];
        if(empty==0) {
            int mask=RelativeFeatures.legalMask(cells);
            for(int d=0;d<4;d++)illegal[d]=(mask&(1<<d))==0?1:0;
            return new Risks(mask==0?1:0,illegal,failure);
        }
        if(!preview) return new Risks(RelativeFeatures.terminalRisk(cells)/10.0,illegal,failure);
        int[][] partners=new int[4][16];
        int[][] expected=new int[4][4];
        for(int d=0;d<4;d++) {
            Arrays.fill(partners[d],-1);
            for(int line=0;line<4;line++) {
                int previous=-1;
                for(int offset=0;offset<4;offset++) {
                    int i=index(d,line,offset);if(cells[i]==0)continue;
                    if(previous>=0&&cells[previous]==cells[i]) {
                        partners[d][previous]=i;partners[d][i]=previous;
                        expected[d][line]|=(1<<previous)|(1<<i);previous=-1;
                    } else previous=i;
                }
            }
        }
        int[] bad=new int[4],broken=new int[4];int terminal=0;
        byte[] spawned=cells.clone();
        for(int slot=0;slot<16;slot++) if(cells[slot]==0) {
            for(int value=1;value<=2;value++) {
                spawned[slot]=(byte)value;int mass=value==1?9:1,mask=RelativeFeatures.legalMask(spawned);
                if(mask==0)terminal+=mass;
                for(int d=0;d<4;d++) {
                    if((mask&(1<<d))==0)bad[d]+=mass;
                    // Only this row/column changed. Track original partners, including merges stolen by the new tile.
                    int line=(d==0||d==2)?slot%4:slot/4;
                    if(expected[d][line]==0)continue;
                    int previous=-1,retained=0;
                    for(int offset=0;offset<4;offset++) {
                        int i=index(d,line,offset);if(spawned[i]==0)continue;
                        if(previous>=0&&spawned[previous]==spawned[i]) {
                            if(partners[d][previous]==i)retained|=(1<<previous)|(1<<i);
                            previous=-1;
                        } else previous=i;
                    }
                    if(retained!=expected[d][line])broken[d]+=mass;
                }
            }
            spawned[slot]=0;
        }
        for(int d=0;d<4;d++) {illegal[d]=bad[d]/(10.0*empty);failure[d]=broken[d]/(10.0*empty);}
        return new Risks(terminal/(10.0*empty),illegal,failure);
    }
}
