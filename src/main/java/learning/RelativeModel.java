package learning;

import game.*;
import java.io.*;
import java.util.*;

/** V12 shared relative board scorer, transition tables and a bounded, jointly learned preview. */
final class RelativeModel {
    static final int GATES=17*17*2, MAX_ENTRIES=2_000_000;
    private static final class Entry {
        double value,exposure;
        Entry(double value,double exposure) { this.value=value;this.exposure=exposure; }
    }
    private final Map<Long,Entry> table=new HashMap<>();
    private final Set<Long> changed=new HashSet<>();
    private long epoch, copiedEpoch=-1, updates;
    private RelativeModel copiedSource;
    private final double[] trust, trustExposure;
    private final RelativeFeatures.Cache cache;
    private boolean previewEnabled;
    RelativeModel(RelativeFeatures.Cache cache,boolean preview) {
        this.cache=cache;previewEnabled=preview;trust=new double[sizeAware()?GATES*17:GATES];trustExposure=new double[trust.length];
    }
    boolean sizeAware() { return cache.vocabulary==3; }
    long updates() { return updates; }
    int parameters() { return table.size()+trust.length; }
    boolean previewEnabled() { return previewEnabled; }
    boolean contextualNeighbours() { return cache.contextualNeighbours; }
    RelativeFeatures.Cache cache() { return cache; }
    /** Experimental fork: preserve every prediction and exposure before contexts learn independently. */
    RelativeModel withContextualNeighbours(RelativeFeatures.Cache contextualCache) {
        if(contextualNeighbours()||!contextualCache.contextualNeighbours) throw new IllegalStateException("Expected a v12 source and contextual destination");
        long neighbours=table.keySet().stream().filter(k->RelativeFeatures.family(k)==2).count();
        if(table.size()+7*neighbours>MAX_ENTRIES)throw new IllegalStateException("Insufficient table capacity for contextual fork");
        RelativeModel result=new RelativeModel(contextualCache,previewEnabled);result.updates=updates;
        table.forEach((key,entry)->{
            if(RelativeFeatures.family(key)==2) for(int c=0;c<8;c++)result.table.put(RelativeFeatures.contextualNeighbourKey(key,c),new Entry(entry.value,entry.exposure));
            else result.table.put(key,new Entry(entry.value,entry.exposure));
        });
        System.arraycopy(trust,0,result.trust,0,GATES);System.arraycopy(trustExposure,0,result.trustExposure,0,GATES);
        return result;
    }
    void setPreview(boolean enabled) { previewEnabled=enabled; }
    private double weight(long key) { Entry e=table.get(key);return e==null?0:e.value; }
    private double exposure(long key) { Entry e=table.get(key);return e==null?0:e.exposure; }
    private double dot(long[] keys) { double value=0; for(long key:keys) value+=weight(key);return value; }
    private double dot(long[] keys,double[] amounts) {
        if(amounts==null)return dot(keys);
        double value=0;for(int i=0;i<keys.length;i++)value+=weight(keys[i])*amounts[i];return value;
    }
    private double dot(RelativeFeatures.Position position) { return dot(position.keys(),position.amounts()); }
    record Evaluation(RelativeFeatures.Action facts, RelativeFeatures.Continuation continuation, double boardValue,
                      double delta, int gate, double trust, double correction, double total) {}
    private int gate(RelativeFeatures.Action facts,RelativeFeatures.Continuation next,double delta) {
        int remaining=Math.max(0,facts.after().empty()-1), risk=(int)Math.ceil((sizeAware()?next.mergeFailure():next.gapExposure())*16);
        if(sizeAware())return ((remaining*17+risk)*17+(int)Math.ceil(next.illegalProbability()*16))*2+(delta>=0?1:0);
        return (remaining*17+risk)*2+(delta>=0?1:0);
    }
    Evaluation evaluate(byte[] cells,int action) {
        var facts=cache.action(cells,action,previewEnabled); double base=dot(facts.after());
        RelativeFeatures.Continuation selected=null; double delta=0,confidence=0,correction=0;int selectedGate=-1;
        for(var next:facts.continuations()) {
            double difference=dot(next.end())-base; int g=gate(facts,next,difference);
            double adjustment=trust[g]*difference;
            if(selected==null||adjustment>correction||adjustment==correction&&difference>delta) {
                selected=next;delta=difference;confidence=trust[g];correction=adjustment;selectedGate=g;
            }
        }
        return new Evaluation(facts,selected,base,delta,selectedGate,confidence,correction,base+dot(facts.transition(),facts.amounts())+correction);
    }
    double[] predict(byte[] cells) {
        double[] result=new double[4];Arrays.fill(result,Double.NEGATIVE_INFINITY);
        int legal=RelativeFeatures.legalMask(cells);
        for(int a=0;a<4;a++) if((legal&(1<<a))!=0) result[a]=evaluate(cells,a).total;
        return result;
    }
    private static void add(Map<Long,Double> into,long[] keys,double amount) {
        if(amount==0) return;
        for(long key:keys) into.merge(key,amount,Double::sum);
    }
    private static void add(Map<Long,Double> into,long[] keys,double[] amounts,double amount) {
        if(amounts==null){add(into,keys,amount);return;}
        if(amount==0)return;
        for(int i=0;i<keys.length;i++)into.merge(keys[i],amount*amounts[i],Double::sum);
    }
    private static void add(Map<Long,Double> into,RelativeFeatures.Position position,double amount) {
        add(into,position.keys(),position.amounts(),amount);
    }
    /** One residual for the complete move estimate. Hypothetical continuations never become replay records. */
    double fit(byte[][] boards,int[] actions,double[] targets,double[] importance,double[] residuals) {
        int size=boards.length; if(size==0||actions.length!=size||targets.length!=size) throw new IllegalArgumentException("Invalid relative batch");
        Map<Long,double[]> gradient=new HashMap<>(); double[] gateGradient=new double[trust.length],gateSeen=new double[trust.length];
        Evaluation[] examples=new Evaluation[size];double loss=0;
        for(int i=0;i<size;i++) {
            var e=examples[i]=evaluate(boards[i],actions[i]); double error=e.total-targets[i],w=importance==null?1:importance[i];
            if(!Double.isFinite(targets[i])||!Double.isFinite(w)||w<=0||w>2) throw new IllegalArgumentException("Invalid relative target/importance");
            if(residuals!=null) residuals[i]=-error;loss+=w*error*error/2;
            Map<Long,Double> derivative=new HashMap<>();
            add(derivative,e.facts.after(),1-e.trust);
            if(e.continuation!=null) add(derivative,e.continuation.end(),e.trust);
            add(derivative,e.facts.transition(),e.facts.amounts(),1);
            double norm=0;for(double count:derivative.values()) norm+=count*count;
            for(var item:derivative.entrySet()) {
                double count=item.getValue();var g=gradient.computeIfAbsent(item.getKey(),ignored->new double[2]);
                g[0]+=w*error*count/(Math.max(1,norm)*size);g[1]+=w*Math.abs(count)/size;
            }
            if(e.gate>=0&&e.delta!=0) {
                // Normalize this dimension separately: a large board value must not freeze all board-table learning.
                gateGradient[e.gate]+=w*error*e.delta/((1+e.delta*e.delta)*size);gateSeen[e.gate]+=w/size;
            }
        }
        Map<Long,Double> change=new HashMap<>();
        for(var item:gradient.entrySet()) change.put(item.getKey(),AdditiveModel.contextRate(exposure(item.getKey())+item.getValue()[1])*item.getValue()[0]);
        double[] gateChange=new double[trust.length];
        for(int i=0;i<trust.length;i++) gateChange[i]=trust[i]-clamp(trust[i]-AdditiveModel.contextRate(trustExposure[i]+gateSeen[i])*gateGradient[i]);
        // Bound the change of every candidate, including a possible switch in the selected continuation.
        double bound=0;
        for(var e:examples) {
            double a=absoluteChange(e.facts.after().keys(),e.facts.after().amounts(),change),t=absoluteChange(e.facts.transition(),e.facts.amounts(),change),largest=a;
            for(var next:e.facts.continuations()) {
                double b=absoluteChange(next.end().keys(),next.end().amounts(),change),d=dot(next.end())-e.boardValue;
                int positive=gate(e.facts,next,1),negative=gate(e.facts,next,-1);
                double dg=Math.max(Math.abs(gateChange[positive]),Math.abs(gateChange[negative]));
                largest=Math.max(largest,Math.max(a,b)+dg*(Math.abs(d)+a+b));
            }
            bound=Math.max(bound,t+largest);
        }
        double scale=bound>8?8/bound:1;
        for(var item:change.entrySet()) {
            Entry entry=table.get(item.getKey());
            if(entry==null) { if(table.size()>=MAX_ENTRIES) continue;entry=new Entry(0,0);table.put(item.getKey(),entry); }
            entry.value-=scale*item.getValue();entry.exposure+=gradient.get(item.getKey())[1];changed.add(item.getKey());
        }
        for(int i=0;i<trust.length;i++) { trust[i]=clamp(trust[i]-scale*gateChange[i]);trustExposure[i]+=gateSeen[i]; }
        updates++; copiedSource=null;
        return loss/size;
    }
    private static double clamp(double x) { return Math.max(0,Math.min(1,x)); }
    private static double absoluteChange(long[] keys,Map<Long,Double> change) {
        double result=0;for(long key:keys) result+=Math.abs(change.getOrDefault(key,0.0));return result;
    }
    private static double absoluteChange(long[] keys,double[] amounts,Map<Long,Double> change) {
        if(amounts==null)return absoluteChange(keys,change);
        double result=0;for(int i=0;i<keys.length;i++)result+=Math.abs(amounts[i]*change.getOrDefault(keys[i],0.0));return result;
    }
    void copyWeightsFrom(RelativeModel source) {
        if(source==this) return;
        if(cache.vocabulary!=source.cache.vocabulary)throw new IllegalArgumentException("Mismatched relative vocabularies");
        if(copiedSource!=source||copiedEpoch!=source.epoch) {
            table.clear();source.table.forEach((k,e)->table.put(k,new Entry(e.value,0)));
        } else for(long k:source.changed) {
            Entry e=table.get(k);if(e==null)table.put(k,new Entry(source.weight(k),0));else e.value=source.weight(k);
        }
        System.arraycopy(source.trust,0,trust,0,trust.length);previewEnabled=source.previewEnabled;
        source.changed.clear();source.epoch++;copiedSource=source;copiedEpoch=source.epoch;
        changed.clear();epoch++;
    }
    private double familySum(long[] keys,int family) {
        double result=0;for(long key:keys) if(RelativeFeatures.family(key)==family) result+=weight(key);return result;
    }
    private String changes(long[] before,long[] after,int family) {
        Map<Long,Double> counts=new TreeMap<>();add(counts,before,-1);add(counts,after,1);
        var changed=counts.entrySet().stream().filter(e->e.getValue()!=0&&RelativeFeatures.family(e.getKey())==family)
                .sorted(Comparator.<Map.Entry<Long,Double>>comparingDouble(e->Math.abs(e.getValue()*weight(e.getKey()))).reversed()).limit(3).toList();
        if(changed.isEmpty()) return "No change in these contributions";
        StringJoiner result=new StringJoiner("; ");
        for(var e:changed) result.add(String.format(Locale.ROOT,"%+.0f × %s",e.getValue(),RelativeFeatures.describe(e.getKey())));
        return result.toString();
    }
    AdditiveModel.Evaluation explain(Board board,Direction direction) {
        if(sizeAware())return explainSized(board,direction);
        var e=evaluate(board.cells(),direction.ordinal());var before=e.facts.before().keys();var after=e.facts.after().keys();
        List<AdditiveModel.Contribution> rows=new ArrayList<>();
        rows.add(new AdditiveModel.Contribution("Current board reference",BoardFacts.Group.BASE,"Same reference for every candidate move",dot(before)*Learner.SCORE_SCALE));
        for(int f=1;f<=8;f++) rows.add(new AdditiveModel.Contribution("Board change: "+RelativeFeatures.NAMES[f],RelativeFeatures.GROUPS[f],
                changes(before,after,f),(familySum(after,f)-familySum(before,f))*Learner.SCORE_SCALE));
        for(long key:e.facts.transition()) rows.add(new AdditiveModel.Contribution(RelativeFeatures.NAMES[RelativeFeatures.family(key)],
                RelativeFeatures.GROUPS[RelativeFeatures.family(key)],RelativeFeatures.describe(key),weight(key)*Learner.SCORE_SCALE));
        String preview=e.continuation==null?"No hypothetical continuation":String.format(Locale.ROOT,
                "Then %s, omitting spawn; learned trust %.1f%%; gap occupancy %.1f%% (not plan-failure probability); potential board change %+.1f points",
                Direction.at(e.continuation.direction()),e.trust*100,e.continuation.gapExposure()*100,e.delta*Learner.SCORE_SCALE);
        for(int f=1;f<=8;f++) rows.add(new AdditiveModel.Contribution("Preview change: "+RelativeFeatures.NAMES[f],BoardFacts.Group.PREVIEW,
                preview+(e.continuation==null?"":"; "+changes(after,e.continuation.end().keys(),f)),
                e.continuation==null?0:e.trust*(familySum(e.continuation.end().keys(),f)-familySum(after,f))*Learner.SCORE_SCALE));
        return new AdditiveModel.Evaluation(direction,e.total*Learner.SCORE_SCALE,List.copyOf(rows));
    }
    private RankingCatalog.Entry entry(String name,long key) { return new RankingCatalog.Entry(name,weight(key)*Learner.SCORE_SCALE,exposure(key)); }
    RankingCatalog rankings(String method) {
        if(sizeAware())return sizedRankings(method);
        List<RankingCatalog.Factor> factors=new ArrayList<>();
        List<String> contexts=new ArrayList<>();List<List<RankingCatalog.Entry>> positions=new ArrayList<>();
        for(int gap=0;gap<62;gap++) for(int equal=1;equal<=16;equal++) {
            contexts.add(RelativeFeatures.role(gap)+"; "+equal+" tile(s) of this value");List<RankingCatalog.Entry> rows=new ArrayList<>();
            for(int border=0;border<3;border++) rows.add(entry(RelativeFeatures.border(border),RelativeFeatures.key(1,((long)gap<<6)|((equal-1)<<2)|border)));
            positions.add(List.copyOf(rows));
        }
        factors.add(new RankingCatalog.Factor("Relative position: unique or tied tiles","Tile positions",
                "One shared relative-position term per tile. Context explicitly fixes its size relative to the maximum and the number of tiles of this value. Other patterns contribute separately.",
                List.copyOf(contexts),positions::get,0,1));
        List<String> spaces=new ArrayList<>();List<List<RankingCatalog.Entry>> spaceRows=new ArrayList<>();
        for(int left=0;left<15;left++) {
            spaces.add(left+" spaces remain after spawn");List<RankingCatalog.Entry> rows=new ArrayList<>();
            for(int made=0;made<=Math.min(8,left+1);made++) rows.add(entry("Creates "+made+" space(s)",RelativeFeatures.key(9,((long)left<<4)|made)));
            spaceRows.add(List.copyOf(rows));
        }
        factors.add(new RankingCatalog.Factor("Space created × space remaining","Empty cells","Joint first-slide table; one new tile occupies a space. These are model contributions, not fixed merge rewards.",List.copyOf(spaces),spaceRows::get,0,0));
        List<RankingCatalog.Entry> risks=new ArrayList<>();for(int r:new int[]{0,1,9,10}) risks.add(entry((r*10)+"%",RelativeFeatures.key(11,r)));
        factors.add(RankingCatalog.fixed("Reachable immediate game-over probabilities","Effects of the next tile","Only probabilities possible under the 90% two / 10% four spawn rules. Values are learned; no strategic penalty is imposed.",risks,0));
        long[] keys=table.keySet().stream().mapToLong(Long::longValue).sorted().toArray();
        for(int family=0;family<RelativeFeatures.NAMES.length;family++) {
            List<RankingCatalog.Entry> rows=new ArrayList<>();
            for(long key:keys) if(RelativeFeatures.family(key)==family) {
                double points=weight(key)*Learner.SCORE_SCALE,support=exposure(key);
                rows.add(new RankingCatalog.Entry(()->RelativeFeatures.describe(key),points,support));
            }
            factors.add(RankingCatalog.fixed(RelativeFeatures.NAMES[family]+" — stored entries",RelativeFeatures.GROUPS[family].label,
                    "Exact stored coefficients. Relative tables share rotations/reflections. Contributions repeat per matching tile or pattern; views of the same coefficient must not be added together.",rows,0));
        }
        List<String> gateContexts=new ArrayList<>();List<List<RankingCatalog.Entry>> gates=new ArrayList<>();
        for(int remaining=0;remaining<15;remaining++) for(int sign=0;sign<2;sign++) {
            gateContexts.add(remaining+" spaces after spawn; hypothetical change "+(sign==1?"nonnegative":"negative"));List<RankingCatalog.Entry> rows=new ArrayList<>();
            for(int risk=0;risk<=16;risk++) {
                int g=(remaining*17+risk)*2+sign;
                rows.add(new RankingCatalog.Entry(risk==0?"No gap exposure":String.format(Locale.ROOT,"Gap exposure (%.2f%%, %.2f%%]",(risk-1)*100/16.0,risk*100/16.0),trust[g]*100,trustExposure[g]));
            }
            gates.add(List.copyOf(rows));
        }
        factors.add(new RankingCatalog.Factor("Preview trust (percent, not model points)","Conditional next-move preview",
                "This table is a multiplier in PERCENT, bounded 0–100. Difference is percentage points. It scales only the selected continuation's board-value difference; it never adds a second full estimate.",List.copyOf(gateContexts),gates::get,1,0,"percentage points"));
        return new RankingCatalog(method,List.copyOf(factors));
    }
    private static BoardFacts.Group sizedGroup(int family) {
        return family==12?BoardFacts.Group.NEIGHBOURS:RelativeFeatures.GROUPS[family];
    }
    private double sizedSum(RelativeFeatures.Position p,int family,boolean size) {
        double sum=0;for(int i=0;i<p.keys().length;i++) {
            long key=p.keys()[i];if(RelativeFeatures.family(key)==family&&SizedFeatures.sized(key)==size)sum+=weight(key)*p.amounts()[i];
        }
        return sum;
    }
    private String sizedChanges(RelativeFeatures.Position before,RelativeFeatures.Position after,int family,boolean size) {
        Map<Long,Double> difference=new TreeMap<>();add(difference,before,-1);add(difference,after,1);
        StringJoiner result=new StringJoiner("; ");
        difference.entrySet().stream().filter(e->e.getValue()!=0&&RelativeFeatures.family(e.getKey())==family&&SizedFeatures.sized(e.getKey())==size)
                .sorted(Comparator.<Map.Entry<Long,Double>>comparingDouble(e->Math.abs(e.getValue()*weight(e.getKey()))).reversed()).limit(3)
                .forEach(e->result.add(String.format(Locale.ROOT,"%+.2f input units × %s",e.getValue(),SizedFeatures.describe(e.getKey()))));
        return result.length()==0?"No change in these contributions":result.toString();
    }
    private AdditiveModel.Evaluation explainSized(Board board,Direction direction) {
        var e=evaluate(board.cells(),direction.ordinal());var before=e.facts.before();var after=e.facts.after();
        List<AdditiveModel.Contribution> rows=new ArrayList<>();
        rows.add(new AdditiveModel.Contribution("Current board reference",BoardFacts.Group.BASE,"Common reference, counted once",dot(before)*Learner.SCORE_SCALE));
        String preview=e.continuation==null?"No physically possible hypothetical continuation":String.format(Locale.ROOT,
                "Then %s, omitting spawn; learned trust %.1f%%; slide impossible %.1f%%; at least one planned original pair disrupted %.1f%%; gap occupancy %.1f%%",
                Direction.at(e.continuation.direction()),e.trust*100,e.continuation.illegalProbability()*100,e.continuation.mergeFailure()*100,e.continuation.gapExposure()*100);
        for(int f:new int[]{1,2,3,4,5,6,7,8,12}) for(int component=0;component<((f<=6||f==12)?2:1);component++) {
            boolean size=component==1;String label=SizedFeatures.NAMES[f]+((f<=6||f==12)?(size?" — size effect":" — base effect"):"");
            rows.add(new AdditiveModel.Contribution("Board change: "+label,sizedGroup(f),sizedChanges(before,after,f,size),
                    (sizedSum(after,f,size)-sizedSum(before,f,size))*Learner.SCORE_SCALE));
            if(e.continuation!=null)rows.add(new AdditiveModel.Contribution("Preview change: "+label,BoardFacts.Group.PREVIEW,
                    preview+"; "+sizedChanges(after,e.continuation.end(),f,size),
                    e.trust*(sizedSum(e.continuation.end(),f,size)-sizedSum(after,f,size))*Learner.SCORE_SCALE));
        }
        if(e.continuation==null)rows.add(new AdditiveModel.Contribution("Preview",BoardFacts.Group.PREVIEW,preview,0));
        for(int i=0;i<e.facts.transition().length;i++) {
            long key=e.facts.transition()[i];int f=RelativeFeatures.family(key);
            rows.add(new AdditiveModel.Contribution(SizedFeatures.NAMES[f],sizedGroup(f),String.format(Locale.ROOT,"%.3f input units × %s",e.facts.amounts()[i],SizedFeatures.describe(key)),
                    weight(key)*e.facts.amounts()[i]*Learner.SCORE_SCALE));
        }
        return new AdditiveModel.Evaluation(direction,e.total*Learner.SCORE_SCALE,List.copyOf(rows));
    }
    private RankingCatalog sizedRankings(String method) {
        List<RankingCatalog.Factor> factors=new ArrayList<>();
        for(int component=0;component<2;component++) {
            List<String> contexts=new ArrayList<>();List<List<RankingCatalog.Entry>> values=new ArrayList<>();
            for(int gap=0;gap<62;gap++)for(int count=1;count<=16;count++) {
                contexts.add(RelativeFeatures.role(gap)+"; "+count+" tile(s) of this value");List<RankingCatalog.Entry> rows=new ArrayList<>();
                rows.add(new RankingCatalog.Entry("interior (fixed reference)",0,0));
                for(int border=1;border<=2;border++)rows.add(entry(RelativeFeatures.border(border),RelativeFeatures.key(1,((long)gap<<6)|((count-1)<<2)|border)|(component==1?SizedFeatures.SIZE:0)));
                values.add(List.copyOf(rows));
            }
            factors.add(new RankingCatalog.Factor("Relative position — "+(component==0?"base":"size coefficient"),"Tile positions",
                    "Contribution = base + size coefficient × actual tile / 256. Interior is the zero reference for this term. Pair and arrangement adjustments also contribute; this is not a unique causal strategy value.",
                    List.copyOf(contexts),values::get,0,0,component==0?"model points":"model points per 256 tile points"));
        }
        long[] stored=table.keySet().stream().mapToLong(Long::longValue).sorted().toArray();
        for(int family=0;family<SizedFeatures.NAMES.length;family++)for(int component=0;component<((family>=1&&family<=6||family==12)?2:1);component++) {
            boolean size=component==1;List<RankingCatalog.Entry> rows=new ArrayList<>();
            for(long key:stored)if(RelativeFeatures.family(key)==family&&SizedFeatures.sized(key)==size) {
                double points=weight(key)*Learner.SCORE_SCALE,support=exposure(key);
                rows.add(new RankingCatalog.Entry(()->SizedFeatures.describe(key),points,support));
            }
            if(family==11&&rows.isEmpty())for(int r:new int[]{0,1,9,10})rows.add(entry((r*10)+"%",RelativeFeatures.key(11,r)));
            List<RankingCatalog.Entry> frozen=List.copyOf(rows);
            String explanation=(family==3||family==5||family==6)?"Adjustment relative to the sorted arrangement of the same contents, sharing symmetry. Reference coefficients are fixed at zero. Other families overlap; interpret the complete explanation together.":
                    family==12?"Additional pair-position effect relative to both tiles being interior, beyond basic position and neighbour terms.":
                    "Shared coefficients across tile sizes. Multiply a size coefficient by the largest involved tile / 256. No automatic positive multiplier reward. These tables and position summaries reuse the same entries.";
            factors.add(new RankingCatalog.Factor(SizedFeatures.NAMES[family]+(size?" — size coefficients":" — base / numeric coefficients"),sizedGroup(family).label,explanation,
                    List.of("Shared across tile values"),ignored->frozen,0,0,size?"model points per 256 tile points":family==8?"model points per 256 largest-tile points":family==10?"model points per 256 earned points":"model points"));
        }
        List<String> contexts=new ArrayList<>();List<List<RankingCatalog.Entry>> values=new ArrayList<>();
        for(int left=0;left<17;left++)for(int merge=0;merge<17;merge++)for(int sign=0;sign<2;sign++) {
            contexts.add(left+" spaces after spawn; pair disruption "+riskLabel(merge)+"; board change "+(sign==1?"nonnegative":"negative"));
            List<RankingCatalog.Entry> rows=new ArrayList<>();for(int illegal=0;illegal<17;illegal++) {
                int g=((left*17+merge)*17+illegal)*2+sign;
                rows.add(new RankingCatalog.Entry("Slide impossible "+riskLabel(illegal),trust[g]*100,trustExposure[g]));
            }
            values.add(List.copyOf(rows));
        }
        factors.add(new RankingCatalog.Factor("Preview trust (percent)","Conditional next-move preview",
                "Learned multiplier on the board-value difference. Context uses exact one-spawn slide and original-pair risks, bucketed for learning. Impossible continuations are excluded. Trust is not a probability.",
                List.copyOf(contexts),values::get,0,0,"percentage points"));
        return new RankingCatalog(method,factors);
    }
    private static String riskLabel(int bucket) { return bucket==0?"0%":String.format(Locale.ROOT,"(%.2f%%, %.2f%%]",(bucket-1)*100/16.0,bucket*100/16.0); }
    void write(DataOutputStream out) throws IOException {
        out.writeInt(cache.vocabulary);out.writeBoolean(previewEnabled);out.writeLong(updates);out.writeInt(table.size());
        for(long key:table.keySet().stream().mapToLong(Long::longValue).sorted().toArray()) {out.writeLong(key);out.writeDouble(weight(key));out.writeDouble(exposure(key));}
        for(int i=0;i<trust.length;i++) {out.writeDouble(trust[i]);out.writeDouble(trustExposure[i]);}
    }
    static RelativeModel read(DataInputStream in,RelativeFeatures.Cache cache) throws IOException {
        int vocabulary=in.readInt();if(vocabulary<1||vocabulary>3) throw new IOException("Unsupported relative vocabulary");
        if(cache.vocabulary!=vocabulary)cache=new RelativeFeatures.Cache(vocabulary);
        RelativeModel result=new RelativeModel(cache,in.readBoolean());result.updates=in.readLong();int count=in.readInt();
        if(count<0||count>MAX_ENTRIES||result.updates<0) throw new IOException("Invalid relative model size");
        long previous=-1;
        for(int i=0;i<count;i++) {
            long key=in.readLong();double value=in.readDouble(),exposure=in.readDouble();
            if(key<=previous||RelativeFeatures.family(key)>=(vocabulary==3?SizedFeatures.NAMES.length:RelativeFeatures.NAMES.length)||!Double.isFinite(value)||!Double.isFinite(exposure)||exposure<0) throw new IOException("Invalid relative coefficient");
            if(vocabulary!=3&&RelativeFeatures.family(key)==2) {
                long context=(key&0x00ffffffffffffffL)>>>14;
                if(vocabulary==1?context!=0:context<1||context>8)throw new IOException("Invalid neighbour vocabulary context");
            }
            previous=key;result.table.put(key,new Entry(value,exposure));
        }
        for(int i=0;i<result.trust.length;i++) { result.trust[i]=in.readDouble();result.trustExposure[i]=in.readDouble();
            if(!Double.isFinite(result.trust[i])||result.trust[i]<0||result.trust[i]>1||!Double.isFinite(result.trustExposure[i])||result.trustExposure[i]<0) throw new IOException("Invalid preview trust"); }
        return result;
    }
}
