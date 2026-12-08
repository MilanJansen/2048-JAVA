package learning;

import java.util.*;

/** V13: shared relative keys with numeric size inputs and explicit arrangement references. */
final class SizedFeatures {
    static final long SIZE=1L<<55;
    static final String[] NAMES={"Shared estimate","Tile position (interior reference)","Neighbour relationships (one per physical pair)",
            "Neighbour arrangement adjustment","Separated equal-pair access","Line arrangement adjustment","Square arrangement adjustment",
            "Space with available directions","Exact largest-tile size","Space created with space remaining","Points made by this slide",
            "Immediate game-over probability","Pair position combination (interior reference)"};
    static boolean sized(long key) { return (key&SIZE)!=0; }
    static long plain(long key) { return key&~SIZE; }
    static final class Builder {
        long[] keys=new long[512];double[] amounts=new double[512];int count;
        void add(long key,double amount) {
            if(amount==0)return;
            if(count==keys.length) { keys=Arrays.copyOf(keys,count*2);amounts=Arrays.copyOf(amounts,count*2); }
            keys[count]=key;amounts[count++]=amount;
        }
        void factor(int family,long data,int exponent) {
            long key=RelativeFeatures.key(family,data);add(key,1);add(key|SIZE,Math.scalb(1.0,exponent)/Learner.SCORE_SCALE);
        }
    }
    static long ordered(int[] values,int bits) {long result=0;for(int v:values)result=(result<<bits)|v;return result;}
    static long line(int[] values) {
        int[] reverse=values.clone();for(int i=0;i<4;i++)reverse[i]=values[3-i];
        return Math.min(ordered(values,6),ordered(reverse,6));
    }
    static RelativeFeatures.Position extract(byte[] cells) {
        int maximum=0,empty=0;int[] counts=new int[63];
        for(byte c:cells){maximum=Math.max(maximum,c);counts[c]++;if(c==0)empty++;}
        int legal=RelativeFeatures.legalMask(cells),context=RelativeFeatures.neighbourContext(empty,legal);
        Builder b=new Builder();b.add(RelativeFeatures.key(0,0),1);
        for(int i=0;i<16;i++) if(cells[i]>0) {
            int gap=maximum-cells[i],equal=counts[cells[i]],borders=RelativeFeatures.borders(i);
            // Interior is the fixed zero reference; coefficients describe edge/corner differences.
            if(borders!=0)b.factor(1,((long)gap<<6)|((equal-1)<<2)|borders,cells[i]);
            int[] ring=new int[4];int ringMaximum=cells[i];
            for(int d=0;d<4;d++) {
                ring[d]=RelativeFeatures.neighbour(cells,i,d);
                int row=i/4+(d==0?-1:d==2?1:0),col=i%4+(d==1?1:d==3?-1:0);
                if(row<0||row>3||col<0||col>3)continue;
                int j=row*4+col;ringMaximum=Math.max(ringMaximum,cells[j]);
                if(cells[j]!=0&&j<i)continue;
                int large=Math.max(cells[i],cells[j]),small=Math.min(cells[i],cells[j]);
                int relation=small==0?0:large-small+1;
                long pair=((long)context<<12)|((long)(maximum-large)<<6)|relation;
                b.factor(2,pair,large);
                if(small>0) {
                    int first=cells[i]>=cells[j]?borders:RelativeFeatures.borders(j),second=cells[i]>=cells[j]?RelativeFeatures.borders(j):borders;
                    if(cells[i]==cells[j]&&first>second){int tmp=first;first=second;second=tmp;}
                    if(first!=0||second!=0)b.factor(12,(pair<<4)|(first<<2)|second,large);
                }
            }
            long arrangement=RelativeFeatures.cycle(ring,7);int[] reference=ring.clone();Arrays.sort(reference);
            if(arrangement!=RelativeFeatures.cycle(reference,7))
                b.factor(3,((long)gap<<32)|((long)(equal-1)<<28)|arrangement,ringMaximum);
            for(int j=i+1;j<16;j++) if(cells[j]==cells[i]) {
                int distance=Math.abs(i/4-j/4)+Math.abs(i%4-j%4);
                if(distance==1)continue; // Already represented by the physical neighbour pair.
                int stride=i/4==j/4?1:i%4==j%4?4:0,blockers=4;
                if(stride!=0){blockers=0;for(int k=i+stride;k<j;k+=stride)if(cells[k]!=0)blockers++;}
                b.factor(4,((long)gap<<7)|(stride==0?64:0)|(distance<<3)|blockers,cells[i]);
            }
        }
        for(int axis=0;axis<2;axis++)for(int index=0;index<4;index++) {
            int[] values=new int[4];int anchor=0;
            for(int k=0;k<4;k++){int tile=cells[axis==0?index*4+k:k*4+index];anchor=Math.max(anchor,tile);values[k]=tile==0?0:maximum-tile+1;}
            long arrangement=line(values);int[] reference=values.clone();Arrays.sort(reference);
            if(arrangement!=line(reference))b.factor(5,(arrangement<<1)|(index==0||index==3?1:0),anchor);
        }
        for(int row=0;row<3;row++)for(int col=0;col<3;col++) {
            int i=row*4+col;int[] values={cells[i],cells[i+1],cells[i+5],cells[i+4]};int anchor=0;
            for(int k=0;k<4;k++){anchor=Math.max(anchor,values[k]);values[k]=values[k]==0?0:maximum-values[k]+1;}
            long arrangement=RelativeFeatures.cycle(values,6);int[] reference=values.clone();Arrays.sort(reference);
            if(arrangement!=RelativeFeatures.cycle(reference,6))b.factor(6,(arrangement<<2)|(row==1?1:0)+(col==1?1:0),anchor);
        }
        b.add(RelativeFeatures.key(7,((long)empty<<3)|Integer.bitCount(legal)),1);
        b.add(RelativeFeatures.key(8,0),maximum==0?0:Math.scalb(1.0,maximum)/Learner.SCORE_SCALE);
        return new RelativeFeatures.Position(cells,Arrays.copyOf(b.keys,b.count),empty,maximum,legal,Arrays.copyOf(b.amounts,b.count));
    }
    static String describe(long key) {
        boolean size=sized(key);key=plain(key);int family=RelativeFeatures.family(key);long data=key&0x00ffffffffffffffL;
        String text;
        if(family==2||family==12) {
            long pair=family==12?data>>>4:data;int relation=(int)(pair&63),context=(int)(pair>>>12);
            text=RelativeFeatures.role((int)(pair>>>6)&63)+" beside "+(relation==0?"empty":relation==1?"equal tile":(relation-1)+" stages smaller")
                    +"; "+new String[]{"0","1–2","3–5","6+"}[context/2]+" spaces after spawn; "+(context%2==0?"at most 2":"at least 3")+" directions";
            if(family==12)text+="; "+RelativeFeatures.border((int)(data>>>2)&3)+" / "+RelativeFeatures.border((int)data&3)+" versus both interior";
        } else if(family==8)text="Largest tile / 256; exact numeric input, shared across all values";
        else if(family==10)text="Actual slide points / 256; learned coefficient";
        else text=RelativeFeatures.describe(key);
        if(family==3||family==5||family==6)text+="; adjustment versus sorted arrangement of the same contents (reference = 0)";
        if(family==1)text+="; versus interior (reference = 0)";
        if(family>=1&&family<=6||family==12)text+=size?" — size coefficient per 256 points of the largest involved tile":" — base contribution";
        return text;
    }
}
