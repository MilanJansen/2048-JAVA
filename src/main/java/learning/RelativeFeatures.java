package learning;

import game.*;
import java.util.*;

/** V12 observations only: no strategic weights, simulated rewards or random-number access. */
final class RelativeFeatures {
    static final String[] NAMES = {"Shared estimate", "Relative tile position and equal-tile count", "Relative neighbours",
            "Relative neighbour arrangements", "Access to equal tiles", "Relative four-cell lines", "Relative two-by-two patterns",
            "Space with available directions", "Absolute game stage", "Space created with space remaining", "Points made by this slide", "Immediate game-over probability"};
    static final BoardFacts.Group[] GROUPS = {BoardFacts.Group.BASE, BoardFacts.Group.POSITIONS, BoardFacts.Group.NEIGHBOURS,
            BoardFacts.Group.NEIGHBOURS, BoardFacts.Group.SEPARATION, BoardFacts.Group.LINES, BoardFacts.Group.NEIGHBOURS,
            BoardFacts.Group.SPACE_MOVES, BoardFacts.Group.COUNTS, BoardFacts.Group.EMPTY, BoardFacts.Group.POINTS, BoardFacts.Group.SPAWN};
    record Position(byte[] cells, long[] keys, int empty, int maximum, int legal, double[] amounts) {
        Position(byte[] cells,long[] keys,int empty,int maximum,int legal) { this(cells,keys,empty,maximum,legal,null); }
    }
    record Continuation(Position end, int direction, double gapExposure, double illegalProbability, double mergeFailure) {
        Continuation(Position end,int direction,double gapExposure) { this(end,direction,gapExposure,0,0); }
    }
    record Action(Position before, Position after, long[] transition, Continuation[] continuations, double[] amounts) {
        Action(Position before,Position after,long[] transition,Continuation[] continuations) { this(before,after,transition,continuations,null); }
    }
    private record Cells(byte[] cells) {
        @Override public int hashCode() { return Arrays.hashCode(cells); }
        @Override public boolean equals(Object o) { return o instanceof Cells c && Arrays.equals(cells,c.cells); }
    }
    static final class Cache {
        final boolean contextualNeighbours;
        final int vocabulary;
        Cache() { this(false); }
        Cache(boolean contextualNeighbours) { this(contextualNeighbours?2:1); }
        Cache(int vocabulary) { this.vocabulary=vocabulary;this.contextualNeighbours=vocabulary>=2; }
        private final Map<Cells,Position> positions = new LinkedHashMap<>(4096,.75f,true) {
            protected boolean removeEldestEntry(Map.Entry<Cells,Position> e) { return size()>4096; }
        };
        private final Map<Cells,Action[]> actions = new LinkedHashMap<>(1024,.75f,true) {
            protected boolean removeEldestEntry(Map.Entry<Cells,Action[]> e) { return size()>1024; }
        };
        Position position(byte[] cells) {
            Cells key=new Cells(cells); Position found=positions.get(key);
            if(found==null) { found=vocabulary==3?SizedFeatures.extract(cells.clone()):extract(cells.clone(),contextualNeighbours); positions.put(new Cells(found.cells),found); }
            return found;
        }
        Action action(byte[] cells,int direction,boolean preview) {
            Cells key=new Cells(cells); Action[] found=actions.get(key);
            if(found==null) { found=new Action[8]; actions.put(new Cells(cells.clone()),found); }
            int slot=direction+(preview?4:0);
            if(found[slot]!=null) return found[slot];
            Position before=position(cells); Board board=Board.fromCells(cells), slid=board.slide(Direction.at(direction));
            if(slid==board) throw new IllegalArgumentException("Illegal relative action");
            Position after=position(slid.cells());
            if(vocabulary==3) {
                var spawn=SpawnPreview.inspect(after.cells,preview);
                long[] transition={key(9,((long)Math.max(0,after.empty-1)<<4)|(after.empty-before.empty)),key(10,0),key(11,Math.round(spawn.terminal()*10))};
                double[] amounts={1,slid.score()/Learner.SCORE_SCALE,1};
                List<Continuation> next=new ArrayList<>(4);
                if(preview) for(Direction d:Direction.values()) {
                    int a=d.ordinal();
                    if((after.legal&(1<<a))!=0&&spawn.illegal()[a]<1) next.add(new Continuation(position(slid.slide(d).cells()),a,
                            gapExposure(after.cells,d,after.empty),spawn.illegal()[a],spawn.mergeFailure()[a]));
                }
                return found[slot]=new Action(before,after,transition,next.toArray(Continuation[]::new),amounts);
            }
            int created=after.empty-before.empty;
            long gain=slid.score(); int points= gain==0 ? 0 : 64-Long.numberOfLeadingZeros(gain);
            long[] transition={key(9,((long)Math.max(0,after.empty-1)<<4)|created),key(10,points),key(11,terminalRisk(after.cells))};
            List<Continuation> next=new ArrayList<>(4);
            if(preview) for(Direction d:Direction.values()) if((after.legal&(1<<d.ordinal()))!=0) {
                next.add(new Continuation(position(slid.slide(d).cells()),d.ordinal(),gapExposure(after.cells,d,after.empty)));
            }
            return found[slot]=new Action(before,after,transition,next.toArray(Continuation[]::new));
        }
    }
    static long key(int family,long data) { return ((long)family<<56)|data; }
    static int family(long key) { return (int)(key>>>56); }
    static int borders(int i) { return (i/4==0||i/4==3?1:0)+(i%4==0||i%4==3?1:0); }
    static int neighbour(byte[] cells,int cell,int direction) {
        int row=cell/4+(direction==0?-1:direction==2?1:0), col=cell%4+(direction==1?1:direction==3?-1:0);
        return row<0||row>3||col<0||col>3 ? 127 : cells[row*4+col]==0 ? 0 : cells[row*4+col]-cells[cell]+62;
    }
    static long cycle(int[] ring,int bits) {
        long best=Long.MAX_VALUE;
        for(int start=0;start<4;start++) for(int step:new int[]{1,-1}) {
            long packed=0; for(int n=0;n<4;n++) packed=(packed<<bits)|ring[Math.floorMod(start+n*step,4)];
            best=Math.min(best,packed);
        }
        return best;
    }
    static Position extract(byte[] cells) {
        return extract(cells,false);
    }
    static int neighbourContext(int empty,int legal) {
        int left=Math.max(0,empty-1),space=left==0?0:left<=2?1:left<=5?2:3;
        return space*2+(Integer.bitCount(legal)>=3?1:0);
    }
    static long contextualNeighbourKey(long legacyKey,int context) {
        if(family(legacyKey)!=2||context<0||context>=8||(legacyKey&0x00ffffffffffc000L)!=0)
            throw new IllegalArgumentException("Invalid neighbour context/key");
        return legacyKey|((long)(context+1)<<14);
    }
    private static String neighbourContextDescription(int context) {
        return new String[]{"0","1–2","3–5","6+"}[context/2]+" spaces after one spawn; "
                +(context%2==0?"at most 2":"at least 3")+" legal directions before spawn";
    }
    private static Position extract(byte[] cells,boolean contextualNeighbours) {
        int maximum=0,empty=0; int[] counts=new int[63];
        for(byte c:cells) { maximum=Math.max(maximum,c); counts[c]++; if(c==0) empty++; }
        int legal=legalMask(cells),context=neighbourContext(empty,legal);
        long[] buffer=new long[160]; int n=0;
        buffer[n++]=key(0,0);
        for(int i=0;i<16;i++) if(cells[i]>0) {
            int gap=maximum-cells[i],equal=counts[cells[i]];
            buffer[n++]=key(1,((long)gap<<6)|((equal-1)<<2)|borders(i));
            int[] ring=new int[4];
            for(int d=0;d<4;d++) {
                ring[d]=neighbour(cells,i,d);
                if(ring[d]!=127) {
                    long k=key(2,((long)gap<<7)|ring[d]);
                    buffer[n++]=contextualNeighbours?contextualNeighbourKey(k,context):k;
                }
            }
            buffer[n++]=key(3,((long)gap<<32)|((long)(equal-1)<<28)|cycle(ring,7));
            // Each equal pair is counted once; local directed neighbour descriptions are explicitly per tile.
            for(int j=i+1;j<16;j++) if(cells[j]==cells[i]) {
                int stride=i/4==j/4 ? 1 : i%4==j%4 ? 4 : 0, blockers=4;
                if(stride!=0) { blockers=0; for(int k=i+stride;k<j;k+=stride) if(cells[k]!=0) blockers++; }
                int distance=Math.abs(i/4-j/4)+Math.abs(i%4-j%4);
                if(n==buffer.length) buffer=Arrays.copyOf(buffer,n*2);
                buffer[n++]=key(4,((long)gap<<7)|(stride==0?64:0)|(distance<<3)|blockers);
            }
            if(n+10>=buffer.length) buffer=Arrays.copyOf(buffer,buffer.length*2);
        }
        if(n+20>buffer.length) buffer=Arrays.copyOf(buffer,n+20);
        for(int axis=0;axis<2;axis++) for(int line=0;line<4;line++) {
            long forward=0,reverse=0;
            for(int k=0;k<4;k++) {
                int a=axis==0?line*4+k:k*4+line, b=axis==0?line*4+3-k:(3-k)*4+line;
                forward=(forward<<6)|(cells[a]==0?0:maximum-cells[a]+1);
                reverse=(reverse<<6)|(cells[b]==0?0:maximum-cells[b]+1);
            }
            buffer[n++]=key(5,(Math.min(forward,reverse)<<1)|(line==0||line==3?1:0));
        }
        for(int row=0;row<3;row++) for(int col=0;col<3;col++) {
            int i=row*4+col; int[] square={cells[i],cells[i+1],cells[i+5],cells[i+4]};
            for(int j=0;j<4;j++) square[j]=square[j]==0?0:maximum-square[j]+1;
            buffer[n++]=key(6,(cycle(square,6)<<2)|(row==1?1:0)+(col==1?1:0));
        }
        buffer[n++]=key(7,((long)empty<<3)|Integer.bitCount(legal));
        buffer[n++]=key(8,maximum==0?0:(maximum-1)/4);
        long[] keys=Arrays.copyOf(buffer,n); Arrays.sort(keys);
        return new Position(cells,keys,empty,maximum,legal);
    }
    /** O(16) legality: a tile can enter an adjacent empty cell, or an equal pair can merge. */
    static int legalMask(byte[] cells) {
        int mask=0;
        for(int i=0;i<16;i++) if(cells[i]>0) {
            if(i>=4 && (cells[i-4]==0||cells[i-4]==cells[i])) mask|=1;
            if(i%4<3 && (cells[i+1]==0||cells[i+1]==cells[i])) mask|=2;
            if(i<12 && (cells[i+4]==0||cells[i+4]==cells[i])) mask|=4;
            if(i%4>0 && (cells[i-1]==0||cells[i-1]==cells[i])) mask|=8;
        }
        return mask;
    }
    static int terminalRisk(byte[] cells) {
        int empty=0,slot=-1; for(int i=0;i<16;i++) if(cells[i]==0) { empty++;slot=i; }
        if(empty>1) return 0;
        if(empty==0) return legalMask(cells)==0?10:0;
        byte[] spawn=cells.clone(); spawn[slot]=1; int risk=legalMask(spawn)==0?9:0;
        spawn[slot]=2; return risk+(legalMask(spawn)==0?1:0);
    }
    private static int index(Direction d,int line,int offset) {
        return switch(d) { case LEFT->line*4+offset; case RIGHT->line*4+3-offset; case UP->offset*4+line; case DOWN->(3-offset)*4+line; };
    }
    static double gapExposure(byte[] cells,Direction d,int empty) {
        int gaps=0;
        for(int line=0;line<4;line++) {
            int previous=0,at=-1;
            for(int offset=0;offset<4;offset++) {
                int tile=cells[index(d,line,offset)]; if(tile==0) continue;
                if(tile==previous) {
                    for(int k=at+1;k<offset;k++) gaps|=1<<index(d,line,k);
                    previous=0; at=-1;
                } else { previous=tile; at=offset; }
            }
        }
        return empty==0?0:Integer.bitCount(gaps)/(double)empty;
    }
    static String role(int gap) { return gap==0?"Largest tile":gap==1?"Half the largest tile":gap==2?"Quarter of the largest tile":gap+" stages below the largest"; }
    static String border(int n) { return new String[]{"interior","edge","corner"}[n]; }
    static String relation(int n) { return n==0?"empty":n==127?"border":n==62?"equal tile":(n-62)+" stages relative to this tile"; }
    static String describe(long key) {
        int f=family(key); long d=key&0x00ffffffffffffffL;
        return switch(f) {
            case 0->"Shared board estimate";
            case 1->role((int)(d>>>6))+"; "+((d>>>2&15)+1)+" tile(s) of this value; "+border((int)d&3);
            case 2->role((int)((d&16383)>>>7))+" beside "+relation((int)d&127)+" (per directed neighbour)"
                    +(d>>>14==0?"":"; "+neighbourContextDescription((int)(d>>>14)-1));
            case 3->{ StringJoiner ring=new StringJoiner(", "); for(int i=3;i>=0;i--) ring.add(relation((int)(d>>>(i*7))&127));
                yield role((int)(d>>>32))+"; "+((d>>>28&15)+1)+" equal-value tile(s); neighbours ["+ring+"]; rotations/reflections shared"; }
            case 4->role((int)(d>>>7))+" pair; "+((d&64)==0?"aligned, "+(d&7)+" intervening tiles":"different row and column")+"; distance "+(d>>>3&7);
            case 5,6->{ StringJoiner pattern=new StringJoiner(", "); long p=d>>>(f==5?1:2);
                for(int i=3;i>=0;i--) { int v=(int)(p>>>(6*i))&63; pattern.add(v==0?"empty":v==1?"max":"max-"+(v-1)); }
                String location=f==5?((d&1)==1?"Outer":"Inner")+" line":"2×2 "+new String[]{"corner","edge","centre"}[(int)d&3];
                yield location+" ["+pattern+"]; shared symmetry"; }
            case 7->(d>>>3)+" empty cells before spawn; "+(d&7)+" available directions";
            case 8->"Largest tile between "+(1L<<(d*4+1))+" and "+(1L<<Math.min(62,d*4+4))+"; one coarse stage term";
            case 9->"Creates "+(d&15)+" space(s); leaves "+(d>>>4)+" after the actual spawn";
            case 10->d==0?"No points made":"Actual first-slide gain in ["+(1L<<(d-1))+", "+(d==63?Long.MAX_VALUE:(1L<<d)-1)+"] points; learned contribution";
            case 11->(d*10)+"% chance of immediate game over after spawn";
            default->throw new IllegalArgumentException("Unknown relative feature");
        };
    }
}
