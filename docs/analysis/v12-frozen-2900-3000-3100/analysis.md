# V12: the agreed frozen-checkpoint comparison

The subsequent [update-interference investigation](../2026-09-06-v12-update-interference.md) directly traced replay corrections and tested isolated neighbour-weight changes.

Source run: `runs/experiment-20260905-125350_v12`. Completed 600 evaluation games: checkpoints 2,900, 3,000 and 3,100 each played the same 200 fresh seeds. Learning and exploration were disabled. The seed-stream initializer, selected before running the comparison, was 202609051731. The helper checked for overlap with each checkpoint's training and original evaluation seeds.

## Results

| Checkpoint | Mean score | Median | Games below 5,000 |
| --- | ---: | ---: | ---: |
| 2,900 | 10,376 | 11,642 | 19 / 200 |
| 3,000 | 11,787 | 12,356 | 15 / 200 |
| 3,100 | 10,421 | 12,008 | 19 / 200 |

Paired comparisons use the difference between the two checkpoints' scores on each seed:

| Change | Mean difference | Approximate 95% interval |
| --- | ---: | ---: |
| 2,900 to 3,000 | +1,412 (+13.6%) | +589 to +2,234 |
| 3,000 to 3,100 | −1,366 (−11.6%) | −2,161 to −571 |
| 2,900 to 3,100 | +46 (+0.4%) | −735 to +826 |

Intervals use t(199) ≈ 1.972 and are not adjusted for multiple comparisons. The same random seeds provide common randomness, but differing moves lead to differing boards and physical spawn locations. These are finite-sample estimates, not guarantees about every seed or future training.

The larger comparison supports a real rise and subsequent loss of playing strength, returning approximately to checkpoint 2,900's level. The original 32 evaluation games did not detect this. Its timing also differs from the rolling training curve: each training window mixes changing policies, exploration and different seeds; this comparison measures the individual frozen checkpoints.

## What this says about overprediction

The earlier audit found increasing prediction error on the same 30 guaranteed-terminal candidate moves: +8,253 at checkpoint 2,900, +8,474 at 3,000 and +8,901 at 3,100. Their actual remaining score is known exactly, so this is a genuine calibration error, not unlucky future spawns.

Waiting for more training is not an evidence-backed remedy: the measured error has been worsening. However, strength first rose and then fell while this error increased throughout. These results do not establish that inflation caused the loss of strength. A common upward offset can leave action ordering unchanged; unequal increases across candidate moves can change decisions.

A specific hypothesis from the implementation is interference between shared factors: ordinary updates raise contributions also present on ending boards faster than terminal experiences correct the combined estimate. Bootstrapped targets can then carry inflated estimates forward. This remains a hypothesis rather than a demonstrated causal explanation.

The next focused diagnostic should compare changed action rankings and their factor contributions between checkpoints 3,000 and 3,100, then trace which updates move terminal estimates upward. A proposed correction should be tied to that evidence and tested separately for calibration and playing strength. No hand-assigned corner rewards or extra terminal penalties are justified by this comparison.

## Scope and reproduction

No production code or saved models were changed. Before/after hashes verified both the serialized in-memory learners and the source checkpoint files remained unchanged. Evaluation and checks took about 17 seconds across the three checkpoints; this is not a training-speed benchmark.

- [Raw scores](scores.csv)
- [Numerical summary](summary.txt)
- [Source checkpoint hashes](source-sha256.txt)
- Helper: `tools/analysis/V12FrozenComparison.java`
- [Initial analysis](../2026-09-05-v12-2600-3100.md)
