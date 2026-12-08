package training;

import learning.RankingCatalog;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** A compact human report. The UI exposes every stored entry and every curve context. */
public final class RankingReport {
    private RankingReport() {}
    public static void write(Path path, RankingCatalog catalog, String provenance) throws IOException {
        // A report must never replace a model or silently overwrite an existing user file.
        if (path.toString().toLowerCase(Locale.ROOT).endsWith(".model")) throw new IOException("Choose a Markdown report filename, not a model filename.");
        try (var out = Files.newBufferedWriter(path,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW)) {
            out.write("# What this model ranks\n\n" + provenance + "\n\n" + catalog.method() + "\n\n");
            boolean relative = catalog.factors().stream().anyMatch(f -> f.name().equals("Relative position: unique or tied tiles"));
            boolean sized = catalog.factors().stream().anyMatch(f -> f.name().equals("Relative position — base"));
            boolean online = catalog.method().contains("(v14");
            out.write((online ? RankingCatalog.ONLINE_GUIDE : sized ? RankingCatalog.SIZED_GUIDE : relative ? RankingCatalog.RELATIVE_GUIDE : RankingCatalog.GUIDE) + "\n\n" + RankingCatalog.UNITS + "\n\n" + RankingCatalog.EXPOSURE + "\n\n");
            out.write("## Readable comparisons\n\nThese compare exact stored contributions, holding the stated context fixed. They do not compare complete boards.\n\n");
            out.write("| Factor and context | Selected value | Reference | Difference in model points | Minimum recorded exposure across compared values |\n| --- | --- | --- | ---: | ---: |\n");
            for (var f : catalog.factors()) {
                if (f.name().equals("Relative position — base")) { row(out,f,0,2,0);row(out,f,1,2,0);row(out,f,16,2,0); }
                if (f.name().equals("Relative position: unique or tied tiles")) { row(out,f,0,2,1);row(out,f,1,2,1);row(out,f,16,2,1); }
                else if (f.name().equals("Space created × space remaining")) { row(out,f,0,1,0);row(out,f,3,1,0);row(out,f,3,2,1); }
                else if (f.name().equals("Reachable immediate game-over probabilities")) { row(out,f,0,1,0);row(out,f,0,2,0);row(out,f,0,3,0); }
                if (f.name().equals("Largest tile: corner, edge or interior")) for (int context = 7; context <= 11; context++) row(out,f,context,2,1);
                else if (f.name().equals("Largest tile: stay in a corner or move away")) { row(out,f,0,1,0); row(out,f,0,2,0); row(out,f,0,3,0); }
                else if (f.name().equals("Largest tile: keep or lose a close-value neighbour")) { row(out,f,0,1,0); row(out,f,1,1,0); }
                else if (f.name().equals("Empty cells")) { row(out,f,0,2,1); row(out,f,0,4,2); row(out,f,0,8,4); }
                else if (f.name().equals("Available directions before spawn")) { row(out,f,0,2,1); row(out,f,0,3,2); }
                else if (f.name().equals("Chance of game over after spawn")) { row(out,f,0,5,0); row(out,f,0,10,0); }
            }
            if (sized) out.write("\n## How to read these comparisons\n\nRows show the base position difference from the fixed interior reference. Add the size coefficient multiplied by the tile / 256 for the position term on a particular board. Neighbour, pair-position and arrangement adjustments also contribute. No single term is a causal strategy value.\n\n");
            else if (relative) out.write("\n## How to read these comparisons\n\nEach corner row is one relative-position term with an explicit equal-tile count. Other neighbours and patterns can outweigh it. "
                    + "Preview trust is a separate percentage multiplier, not extra score points. In the app, inspect its gap-exposure and remaining-space contexts. A zero exposure count indicates missing update support.\n\n");
            else out.write("\n## How to read the corner comparison\n\nThe corner row adds two position terms: how the model values the largest tile's location, and how it values that specific tile size's location. "
                    + "Cell-specific values, neighbours, movement, line patterns and preview terms also enter a move's total. A positive corner row therefore does not mean the player will always keep its largest tile there. "
                    + "Zero update exposure is a missing-support flag, not evidence that a strategy is neutral.\n\n");
            out.write("## Factor catalogue\n\nEvery named curve and relationship family is listed below. In the app, select a factor and context to inspect its values and choose a reference. "
                    + "Detailed relationship tables include all stored entries; no top-pattern filter is applied. Preview tables show stored interpolation points.\n\n");
            out.write("| Factor | Group | Contexts | Stored/displayed values across contexts |\n| --- | --- | ---: | ---: |\n");
            for (var f : catalog.factors()) {
                long count = 0; for (int context=0; context<f.contexts().size(); context++) count += f.entries().apply(context).size();
                out.write("| " + escape(f.name()) + " | " + escape(f.group()) + " | " + f.contexts().size() + " | " + count + " |\n");
            }
            out.write("\n## A bounded next learning investigation\n\nFirst choose one surprising preference from this overview. Then inspect its contribution alongside the other terms in saved moves. "
                    + "Only if that identifies a concrete mismatch should we propose one change, its expected effect, a fixed compute budget, and a separate playing-strength test. "
                    + "Better-looking coefficients or more accurate score estimates alone do not establish stronger play. This report makes no change to training.\n");
        }
    }
    private static void row(Writer out, RankingCatalog.Factor f, int context, int selected, int reference) throws IOException {
        var rows = f.entries().apply(context); var a = rows.get(selected); var b = rows.get(reference);
        double exposure = Math.min(a.exposure(),b.exposure());
        out.write(String.format(Locale.ROOT,"| %s — %s | %s | %s | %+,.1f | %s |%n",
                escape(f.name()),escape(f.contexts().get(context)),escape(a.condition()),escape(b.condition()),a.points()-b.points(),
                Double.isNaN(exposure) ? "Unavailable" : String.format(Locale.ROOT,"%,.1f",exposure)));
    }
    private static String escape(String text) { return text.replace("|","\\|").replace("\n"," "); }
}
