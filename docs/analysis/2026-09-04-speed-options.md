# Rejected training-speed experiment

Two changes were tested without altering learning targets, training seeds or action selection.

1. **Fork without future reviews** creates a timestamped sibling run with the entire checkpoint state and prior history, then disables future detailed completed-game review rows. V8 checks train identical seeded models with review recording enabled and disabled and compare every game result and the complete serialized learner state.
2. **Parallel frozen evaluation** precomputes the same ordered game seeds and assigns them to at most four workers. Each worker receives an independent serialized learner copy, including independent mutable feature caches. Only its score array is returned. A one-worker/four-worker check compares every model score and random-baseline score in order, and verifies that source learner bytes remain unchanged.

An isolated benchmark used the user's preserved v8 checkpoint at 7,242 games and ran three 32-game evaluations in each mode after warmup. Sequential evaluation took 11.499 seconds; four workers took 5.718 seconds, a 2.01× evaluation-only speedup.

The subsequent 1,000-game continuation did not produce an overall speed improvement. Games 6,501–7,500 of the original review-enabled run took 18.267 minutes and 0.7943 ms per move. Games 7,501–8,500 of the review-disabled fork took 19.005 minutes and 0.8196 ms per move: 4.0% slower overall and 3.2% slower per move. The games were 0.8% longer, which does not account for the full difference. The experiment was therefore removed from the normal desktop path and frozen evaluation was restored to its sequential implementation. Both run folders were preserved.
