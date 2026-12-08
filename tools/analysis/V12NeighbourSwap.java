package learning;

import training.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Two frozen counterfactuals, 200 existing evaluation seeds each. No learning or checkpoint writes. */
public final class V12NeighbourSwap {
    private static Object field(Object object,String name) throws Exception {
        var f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
    }
    @SuppressWarnings("unchecked")
    private static void swap(Learner recipient,Learner donor) throws Exception {
        var into=(Map<Long,Object>)field(field(recipient,"relative"),"table");
        var from=(Map<Long,Object>)field(field(donor,"relative"),"table");
        into.keySet().removeIf(k->RelativeFeatures.family(k)==2);
        from.forEach((k,v)->{if(RelativeFeatures.family(k)==2)into.put(k,v);});
    }
    private static double mean(long[] values){return Arrays.stream(values).average().orElseThrow();}
    private static String paired(long[] variant,long[] baseline){
        double mean=0,variance=0;for(int i=0;i<200;i++)mean+=variant[i]-baseline[i];mean/=200;
        for(int i=0;i<200;i++){double d=variant[i]-baseline[i]-mean;variance+=d*d;}
        return String.format(Locale.ROOT,"%+.2f +/- %.2f (approximate paired 95%%, no multiplicity adjustment)",mean,1.972*Math.sqrt(variance/199/200));
    }
    public static void main(String[] args) throws Exception {
        Path run=Path.of(args[0]),prior=Path.of(args[1]),output=Path.of(args[2]);
        if(Files.exists(output))throw new IOException("Choose a new output directory");Files.createDirectories(output);
        Path pa=run.resolve("checkpoints/game-0003000.model"),pb=run.resolve("checkpoints/game-0003100.model");
        var digest=MessageDigest.getInstance("SHA-256");var ha=digest.digest(Files.readAllBytes(pa));var hb=digest.digest(Files.readAllBytes(pb));
        var a=Checkpoint.load(pa).learner;var b=Checkpoint.load(pb).learner;
        var ab=Checkpoint.load(pa).learner;var ba=Checkpoint.load(pb).learner;swap(ab,b);swap(ba,a);
        long[] originalA=new long[200],originalB=new long[200];int countA=0,countB=0;
        for(String line:Files.readAllLines(prior.resolve("scores.csv")).subList(1,601)) {
            String[] columns=line.split(",");int checkpoint=Integer.parseInt(columns[0]),i=Integer.parseInt(columns[1])-1;
            if(checkpoint==3000){originalA[i]=Long.parseLong(columns[3]);countA++;}
            if(checkpoint==3100){originalB[i]=Long.parseLong(columns[3]);countB++;}
        }
        if(countA!=200||countB!=200)throw new IOException("Expected the completed 200-seed comparison");
        try(var scores=new PrintWriter(Files.newBufferedWriter(output.resolve("scores.csv")));
            var summary=new PrintWriter(Files.newBufferedWriter(output.resolve("summary.txt")))) {
            scores.println("variant,seed_index,score");
            summary.println("Post-hoc diagnostic; same 200 seeds as prior comparison, not a fresh confirmation set. Two variants, 400 games total.");
            for(int index=0;index<2;index++) {
                String name=index==0?"3000_with_3100_neighbours":"3100_with_3000_neighbours";
                System.out.println("Evaluating "+name);System.out.flush();
                long[] results=Trainer.evaluateAgent(index==0?ab:ba,200,202609051731L);
                for(int i=0;i<200;i++)scores.println(name+","+(i+1)+","+results[i]);
                summary.printf(Locale.ROOT,"%s: mean %.2f; change versus own original %s%n",name,mean(results),paired(results,index==0?originalA:originalB));
            }
            if(!Arrays.equals(ha,digest.digest(Files.readAllBytes(pa)))||!Arrays.equals(hb,digest.digest(Files.readAllBytes(pb))))throw new AssertionError("Checkpoint changed");
            summary.println("Original checkpoint file hashes unchanged. Swapped only relative-neighbour table entries; all other weights and preview trust unchanged. Interactions between tables mean a swap is not a complete alternative learning algorithm.");
        }
        System.out.println(Files.readString(output.resolve("summary.txt")));
    }
}
