# Version-5 plateau: human strategy and learned rankings

## Scope and reproducibility

Investigated `runs/experiment-20260903-201708/latest.model`: 20,000 training games, root seed `1460972476130972629`, 12,952,060 moves, and 1,627,749 optimizer updates. The checkpoint uses the stable version-5 learner.

Its SHA-256 before and after frozen-play inspection and alternative-move rollouts was `eae97b59a3801f488ba72e8d27d45cd5c9840dce82f3bdcf38c234e943048055`. No learning updates, model writes, reward changes, or application-code changes were made. Temporary diagnostic programs, raw outputs, and CSVs are in `target/strategy-review`.

The previous 3,000-game development check showed improved score stability but did not establish continued long-run learning. It also failed to check calibration of remaining-score predictions. The new evidence exposes that omission.

## 1. The plateau is measurable

Four historical checkpoints played the same 300 evaluation games, without learning or exploration, using evaluation root seed `20260913`. These seeds differ from the run's scheduled validation seeds.

| Training games | Evaluation mean | Approximate 95% margin | Median | Scores below 5,000 |
| ---: | ---: | ---: | ---: | ---: |
| 1,000 | 10,819.0 | 531.5 | 11,318 | 20/300 |
| 5,000 | 12,199.0 | 544.7 | 12,238 | 8/300 |
| 10,000 | 11,989.8 | 588.5 | 12,174 | 11/300 |
| 20,000 | 12,194.3 | 565.0 | 12,256 | 10/300 |

The paired mean change from game 5,000 to game 20,000 is -4.7 points, with an approximate 95% margin of 776.8. This provides no evidence of improvement over those 15,000 additional training games. The saved training means also flatten: the last three blocks of 5,000 games average 10,868.8, 10,906.5 and 10,946.2 respectively. Those training scores include random exploration and should not be substituted for frozen-policy evaluation.

## 2. Reference human strategies

The [2048.org strategy guide](https://www.2048.org/strategy-tips/) recommends developing large values toward a corner, keeping the supporting edge occupied, repairing small tiles trapped among large ones, and considering subsequent moves. The [2048 League guide](https://www.the2048league.com/strategy) also describes a descending chain, managing space, and avoiding small merges that disrupt the layout.

These are useful diagnostic hypotheses. They are neither proofs of an optimal move nor rules added to the learner. Some guides overstate their guarantees. A full edge only prevents sliding along that edge while its tiles cannot merge; forced moves and deliberate large merges can justify changing a formation.

### Observations from 100 frozen games

The first 100 games of the new evaluation set supplied 68,554 decisions. Unless specified otherwise, strategy measurements use the 54,708 decisions with a largest tile of at least 256. Counts describe decisions within games, not independent statistical observations.

| Human guideline | What the model actually does | Vocabulary and interpretation |
| --- | --- | --- |
| Keep the largest tile anchored in a corner | Among 53,861 positions with a unique largest tile, only 7,639 (14.2%) have it in a corner. When it is corner-held and a legal move could retain it there, the chosen move dislodges it 2,013/7,634 times (26.4%). | Exact tile positions and values are available, but the model has no explicit relationship describing the largest tile, its supporting edge, and whether the move preserves that arrangement. The measured policy has weak commitment to an anchor. |
| Preserve a descending supporting row or column | When a corner-held largest tile has a full, strictly descending edge and some legal move preserves it, the selected move breaks that condition in 363/1,077 cases (33.7%). Strict descent excludes adjacent equal values that could legitimately merge. | Line order, occupancy, tile positions, and neighbour values are represented mostly as separate additive terms. They do not form a learned joint table describing the entire anchored chain. A breach is a disagreement with the guide, not a demonstrated mistake. |
| Keep working space and avoid immediate loss | The chosen move creates the maximum available number of empty cells in 42,371/54,708 decisions (77.4%). In 54,485 positions offering at least one move with zero next-spawn game-over risk, the model never chooses an alternative with positive immediate game-over risk. | Empty cells, available directions and exact next-spawn game-over probability are directly represented. This is evidence that basic survival has been learned. |
| Consider whether a small merge disrupts future structure | Where legal moves have different immediate rewards, it chooses a maximum-reward move in 28,485/43,625 decisions (65.3%). It also sometimes abandons an anchor when both alternatives earn exactly the same immediate points. | The problem cannot be explained simply as always selecting immediate points. Other learned terms can favour dismantling a formation. |
| Plan a sequence that feeds larger merges | The policy combines the current move's facts and statistics about the next spawn/slide. It performs no multi-action search at decision time. Later rewards are intended to propagate through learned continuation estimates. | Long-term planning is possible in principle through those estimates, but their severe calibration failure is documented below. The current joint representation also lacks several relationships used in a human sequence plan. |
| Repair small tiles trapped between larger ones | The code measures equal-tile separation, neighbouring values, and tile positions. This audit does not establish a reliable success/failure rate for repairing traps. | Exact values of the intervening blockers are not jointly conditioned on the pair being connected. Calling every separated pair a trapped pair would overstate what the measurement means. |

The model has learned some local order preferences: for example, its first-row reversal term favours zero changes of direction over one or two, and its first-row space term favours a full row. These partial preferences do not ensure that a larger useful formation wins the full action comparison.

## 3. A concrete disagreement and its actual explanation

In frozen game 3, move 329, the board is:

```text
  0   4 128 512
  2   2   8  32
  0   0   2  32
  0   0   4   2
```

Both UP and DOWN earn 64 immediate points and leave six empty cells before spawning. UP keeps the 512 in the upper-right corner with its upper-row supporting values. DOWN moves the 512 into the second row and breaks that arrangement.

The model selects DOWN. It estimates 86,371.3 remaining points for DOWN and 86,094.2 for UP: a 277.1-point preference.

Several exact contributions favour DOWN:

- Removing three increasing comparisons from the first row contributes **+252.6**. That same scalar curve is used independently of which corner anchors the line and how valuable the ordered tiles are.
- The upper-right tile-position term changes from a 512 to an empty cell, contributing **+228.4**.
- The corresponding tile-value/separation interaction contributes **+240.6** when that corner becomes empty.

Other contributions oppose DOWN and partially cancel these. A single term is not a universal strategy rule: these are overlapping features with shared credit. The useful finding is that the actual calculation rewards parts of dismantling an ordered corner arrangement, even with equal immediate points and empty-cell counts.

### Testing alternative first moves

Before observing rollout results, the audit selected the first qualifying corner-displacement position from each of three different games and the first strict-edge disruption from each of two games. Each legal first move was then followed by the same frozen model over 128 common random seeds (`20260914 + 7919 * replication`). The new random sequences are unrelated to the original trajectory's future random tiles.

| Example | Model's move and mean remaining score | Guide-consistent comparison and mean | Difference: alternative minus chosen, approximate 95% margin |
| --- | --- | --- | --- |
| Game 1, move 328 | RIGHT: 7,498.8 | UP: 8,048.2 | +549.4 ± 1,171.4 |
| Game 1, move 333 | RIGHT: 7,375.5 | DOWN: 7,957.2 | +581.6 ± 1,076.5 |
| Game 2, move 286 | RIGHT: 7,914.1 | LEFT: 8,788.0 | +873.8 ± 1,298.1 |
| Game 2, move 529 | DOWN: 5,881.5 | UP: 5,293.0 | -588.5 ± 734.9 |
| Game 3, move 329 | DOWN: 8,251.5 | UP: 7,368.3 | -883.2 ± 1,232.4 |

These results do not establish that preserving the human formation for one move consistently improves outcomes. All five listed intervals include zero. The continuation is still played by a model that frequently dismantles formations, so this experiment does not measure a complete human strategy. Nor does it justify treating a guide as an optimal-action label. It establishes concrete policy disagreements and weakly informed alternatives for further investigation. All legal alternatives, including those outside the guide, are retained in `counterfactuals.csv`.

## 4. A confirmed score-estimation problem

Across 100 fixed opening boards, the model's initial remaining-score estimates rise from approximately 7,768 at checkpoint 1,000 to 33,153 at 5,000, 55,072 at 10,000, and 88,952 at 20,000. Meanwhile actual evaluation scores plateau near 12,000.

On the same 100 complete audit games, the latest model's mean opening prediction is 88,925.8 and its actual mean final score is 11,220.9. Predictions sampled when the board has a 1,024 tile average 84,570.6 remaining points; the corresponding observed remainders average 3,373.2. These sampled states are correlated within games and illustrate calibration, not independent confidence intervals.

The strongest check uses stored terminal transitions, where future reward is known exactly:

| Latest replay store | Terminal transitions | Predicted value of the final move | Actual points from that move |
| --- | ---: | ---: | ---: |
| Recent | 46/32,768 | 71,533.4 | 5.1 |
| Lifetime | 210/131,072 | 71,259.6 | 4.6 |

For these entries the target contains only the actual final-move reward. There is no unknown continuation to justify the discrepancy.

### Why the corrective signal is failing

The stable additive optimizer uses a Huber threshold of 8 in units scaled by 256. Thus an error of approximately -71,000 points supplies the same capped per-example residual as -2,048 points, before active-term normalization, batch averaging and the learning rate. See `src/main/java/learning/AdditiveModel.java:121`.

Terminal samples are roughly 0.15% of stored transitions. Most other transitions compare one model estimate against another delayed model estimate plus score earned. A common upward offset can largely cancel in nonterminal comparisons; terminals provide the direct constraint that no future score remains. Those terminal corrections are heavily limited.

To check the combined effect, the audit duplicated the actual alternating recent/lifetime sampler and its per-game diversity retries using a separate RNG cloned from the saved state. It drew 4,096 batches, comprising 131,072 examples and 194 terminal samples. All weights and targets remained frozen.

| Signal averaged over those same samples | Mean residual in score units |
| --- | ---: |
| Raw target minus current prediction | **-100.3805** |
| Residual after the optimizer's Huber limitation | **+10.9603** |

A positive residual increases the shared baseline. The clipping therefore reverses the aggregate direction: the unrestricted TD errors call for lowering it, while the implemented loss calls for raising it. This is direct evidence of a problem with correction balance at this checkpoint. It is not an ablation proving that this mechanism explains the entire score plateau.

A uniform increase in every action value would not itself change action rankings. The huge absolute estimates therefore cannot alone prove a particular decision wrong. However, terminal inconsistency and the reversed corrective signal invalidate the interpretation of these numbers as expected remaining game scores and are strong reasons to investigate the learning objective before adding more strategic facts.

### The current evidence counts are not confidence estimates

The shared baseline's step size has fallen from 0.20 initially to approximately 0.005015, or 2.51% of its initial value. Frequently activated facts also slow down. These counts accumulate optimizer exposure, including repeated replay and targets generated by the model itself. They do not count independent confirmations that a fact is correct.

Rare values are still allowed to change quickly. For example, some 2,048-tile parameters retain rates above 0.17. The lifetime reservoir contains only 1,566/131,072 transitions with a 2,048 maximum and none with a 4,096 maximum. The model is still changing, but it has limited evidence from successful late play and its common value level is drifting.

## 5. Representation: information exists, combinations are restricted

All 16 exact tile values are already observed, along with neighbour differences, row/column order, occupancy and spawn effects. The issue is not that the game rules or board are hidden.

The estimator sums 232 separate curves and 21 selected pairwise interactions. It cannot freely assign a distinct value to every combination of those facts. In particular, line direction, occupancy, largest-tile location, and supporting-tile order are not jointly conditioned. Seeing all ingredients does not make the additive model able to represent every relationship among them.

Potential neutral relationships worth discussing include:

- A tile's rank among the board's values, its location, and whether the candidate move relocates it.
- Ordered connected sequences, with their values and available merge paths.
- Occupancy and order of a row or column conditioned on which high tile it supports.
- Equal-valued pairs together with the values and locations of their blockers.

None of these requires a fixed bonus for a corner or a manually preferred direction. Their numerical contributions can still start at zero and be learned from official score. Choosing a representation still makes assumptions, so these additions should be assessed as separate experiments.

Published work shows that learning useful multi-tile patterns from score alone is feasible: [Szubert and Jaskowski's 2014 study](https://www.cs.put.poznan.pl/mszubert/pub/szubert2014cig.pdf) trained n-tuple value functions without human strategy labels. Its experiments used 500,000 training games per run and different representations/update schemes. Its reported performance is not a prediction for this prototype, and its afterstate action selection differs from our requirement that the entire action value start untrained.

## 6. Proposed next experiments for discussion

1. **Repair and measure score calibration first.** Keep the vocabulary and recent/lifetime replay fixed. Investigate a correction rule that can fit expected score and terminal returns, while bounding the total parameter change per batch so one trajectory cannot overwrite broad experience. Terminal replay balance must be distinguished from giving terminal events an extra strategic reward.
2. **Evaluate the meaning of evidence-based slowdown.** Compare the existing exposure schedule against an alternative using independent evidence or measured uncertainty, without assuming that repeated self-generated targets confirm correctness. Change this separately from the target/loss experiment.
3. **Test contextual representation once the feedback is credible.** Use the human patterns above as diagnostic cases. Compare additional named relationships or small n-tuples, with zero initial weights and official score as the only reward.
4. **Measure the same things at every milestone.** Playing score, actual-versus-predicted remainder, terminal prediction error, disagreement examples, and exploration/late-state coverage. Use multiple training seeds and fresh final evaluation seeds. Human-style agreement alone is not the acceptance criterion.

The current evidence supports prioritizing the failed score correction. It does not justify another large training run with unchanged settings, a promise of monotonically improving scores, or hard-coding a human corner strategy into the reward.
