# Ranking audit: information loss, overlapping attribution and impossible previews

Completed the [small-test plan](2026-09-06-ranking-assumptions-plan.md): three independent probes, then four frozen policies in parallel on 64 matched seeds each. No training or production changes. The source was the contextual game-3,500 checkpoint; the preview-trust comparison used contextual game 3,250. These tests replace the proposed 8,000-game extension.

## 1. Exact scale information is lost

Two constructed boards differ by doubling every nonempty tile. Their maximum tiles are 512 and 1024; the small final-spawn tile is respectively 2 and 4. Both have a valid last-downward-slide plus spawn interpretation. For the UP action, the complete first-slide, transition and hypothetical continuation feature keys are identical in the two boards. Their predicted full-game remaining scores are therefore identical: 26,418.948 points. Changing weights cannot distinguish identical inputs.

Yet the exactly calculable points from the specified sequence UP → required random spawn → LEFT are 1,047.272727 and 2,094.545455 respectively. The audit enumerates the actual spawn distribution for this finite-horizon check. It does not feed these truncated returns to the real learner or prescribe a greedy merging policy.

This proves an information limitation: relative patterns plus the coarse absolute-stage grouping merge situations with different score and transition consequences. It does **not** prove that their full-game expected returns differ by exactly a factor of two. The actual future still introduces fixed-size 2/4 tiles, so the whole game is not scale invariant.

Recommended change: retain the shared relative geometry, but expose exact score/spawn scale and allow its effect to interact with relative patterns. Consistent score-unit normalization is one implementation route, with exact relative spawn-size context retained. Both predictions and training targets, including future-value conversions, must use the same units. Simply dividing rewards by the largest tile would change the optimization problem; simply assuming every full-game value doubles would also be unjustified. A separate common additive stage bonus is insufficient to express every scale-by-pattern interaction.

Small acceptance tests should cover distinguishability of known different outcomes, consistent unit conversion across a largest-tile merge, unchanged neutral/random initialization, and the effect of fixed-size new tiles. These can be checked before long training.

## 2. Individual factor values are not uniquely determined by predictions

The current formula does **not** add two complete board estimates:

`B1 + trust × (B2 − B1) = (1 − trust) × B1 + trust × B2`.

The overlap occurs inside the board scorer. An occupied tile has exactly `4 − borders` directed in-board neighbour observations, including empty neighbours. Therefore adding one point to every neighbour coefficient can be cancelled by subtracting `4 − borders` points from every corresponding tile-position coefficient.

The probe changed 996 coefficients this way on an isolated copy covering all first/second candidates for the 256 saved boards. The maximum prediction difference was 0.000000000004 points, numerical rounding. The mathematical identity also explains why preview differences cancel.

Thus the displayed corner-versus-interior contribution can change even though complete predictions do not. Ring, line, square and pair features also describe overlapping information. Directed pair counting is intentional; halving already-trained weights would corrupt their existing interpretation. Joint fitting can compensate for redundant observations, so overlap alone is not proof of poor play or the historical collapse.

Recommended change: establish explicit attribution/reference conventions and, where practical, separate basic relationships from additional interaction effects. Present standalone coefficients as contributions within that convention, not unique causal values for a human strategy. Any exact reparameterization should preserve full predictions. Removing whole feature families would require a separately trained comparison rather than an arbitrary subtraction from trained scores.

## 3. Preview can select a physically impossible next direction

Among 802 candidate first moves on the fixed 256 saved highlights, the selected hypothetical continuation was impossible after every possible actual spawn in 97 cases. All 97 had zero recorded merge-gap exposure. In 83 cases the impossible continuation added a positive adjustment. Adjustments across the 97 ranged from −336.78 to +118.84 points, with mean +3.20.

The current gap metric describes intervening spaces between planned equal pairs. It does not say whether the entire next slide will remain legal. This is a concrete mismatch between the imagined sequence and the game rules. The selected-highlight sample does not estimate its frequency in ordinary play.

Recommended change: exclude a continuation that cannot occur after either spawn when one cell remains empty. The existing immediate-risk calculation already examines those two tile values; its legality masks can be reused without adding a deep search. This changes which imaginary actions exist, not the reward assigned to losing or winning. Other uncertain continuations should retain uncertainty rather than being declared impossible.

## Small frozen-policy screen

Exactly 256 games total, 64 per policy, using stream initializer 202609060606. The two factors were keeping/restoring earlier preview-trust coefficients and keeping/filtering impossible continuations. All other weights remained from game 3,500. No learner parameters or RNGs changed during each evaluation. Earlier trust was an isolated diagnostic substitution, not a proposed learned-model rollback.

| Policy | Mean score | Difference from control, approximate paired 95% margin |
| --- | ---: | ---: |
| Current | 11,417.56 | — |
| Filter impossible continuations | 11,393.25 | −24.31 ±794.58 |
| Earlier preview trust | 11,471.06 | +53.50 ±1,667.76 |
| Both | 11,606.56 | +189.00 ±1,653.50 |

None demonstrates a scoring improvement. The intervals use approximate t(63)=1.998 without multiplicity adjustment. Filtering changed the final score on 14 of the 64 seeds; earlier trust changed scores on all 64, but did not show an average advantage. This weakens a simple claim that restoring preview trust alone repairs the decline, without proving that preview has no role.

The three audits completed in about one second of parallel execution, and the four gameplay checks in about four seconds of parallel execution, excluding compilation and analysis. These timings are diagnostic workloads, not training-speed claims.

## Recommended order

1. Address the missing score/spawn-scale information and test its representational consistency on small cases. This cannot be repaired just by showing an unchanged feature representation more examples.
2. Correct impossible previews independently as a rule-consistency change, without claiming the 64-game screen proved stronger play.
3. Make overlapping factor attribution explicit and develop consistent reference/interaction conventions for human explanations. Do not present coefficient overlap itself as a proven instability cause.

Keep the contextual-neighbour improvement available. Use small fixed datasets and separate branches to test a specific assumption in each candidate; only candidates that pass those mechanism checks should receive a short learning pilot. No further training variants were started in this audit.

## Reproduction and evidence

`tools/analysis/RankingAssumptionProbe.java`, compiled with the main sources and `ContextualNeighbourExperiment.java`, implements modes `scale`, `overlap`, `preview`, `control`, `feasible`, `earlier`, and `earlier-feasible`. Each writes its own files into the chosen new analysis directory, permitting independent processes to run in parallel. Source checkpoint hashes were checked unchanged. The application and original trained models were not modified.

- [Scale probe](ranking-assumption-probes/scale.txt)
- [Attribution identity](ranking-assumption-probes/overlap.txt)
- [Preview probe](ranking-assumption-probes/preview.txt) and [all candidate cases](ranking-assumption-probes/preview-cases.csv)
- [Paired screen comparisons](ranking-assumption-probes/screen-comparisons.csv)
- Raw game scores: [control](ranking-assumption-probes/control-scores.csv), [feasibility](ranking-assumption-probes/feasible-scores.csv), [earlier trust](ranking-assumption-probes/earlier-scores.csv), [both](ranking-assumption-probes/earlier-feasible-scores.csv)
