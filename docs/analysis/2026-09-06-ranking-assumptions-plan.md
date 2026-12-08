# Small ranking-assumption tests

Replace the proposed 8,000-game extension with mechanism tests. No new training or production changes.

Run three independent probes in parallel on the contextual game-3,500 checkpoint:

1. **Lost scale information:** construct two boards with legal last-spawn interpretations and doubled tile values inside the same coarse stage. Check whether all features for the same first move and its previews are identical despite different exactly calculable points from a specified two-move sequence. This is an information/units test, not a greedy reward scheme.
2. **Overlapping attribution:** transfer coefficient values between relative-neighbour and tile-position families using their exact counting relationship. Verify that predictions remain unchanged. This tests whether individual coefficient explanations are identifiable; it does not assume that overlapping features automatically cause poor play.
3. **Impossible previews:** on the existing 256 saved highlights, compare each selected hypothetical next direction with the legal directions after actual possible spawns. Measure impossible continuations, their contributions and whether the current gap-exposure feature detects them. Spawn enumeration is diagnostic only.

Then run a small 2×2 frozen-policy screen in parallel: current versus earlier (game 3,250) preview-trust coefficients, crossed with current preview versus filtering continuations that cannot be played after either spawn when one cell is empty. All other learned values remain from game 3,500. Exactly 64 matched seeds per policy, initializer 202609060606: 256 complete games total, no training. This tests whether drift in the preview trust or impossible continuations has an immediate effect on play. It is not evidence of improved learning, and a noisy winner is not promoted.

Do not halve already-trained neighbour weights: those weights were learned with directed counting. Do not remove whole feature families and treat the resulting coadapted model as a fair learner comparison. Retain relative relationships as the core, and distinguish exact representational problems from hypotheses about the historical score decline.
