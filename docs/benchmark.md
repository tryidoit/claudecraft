# Benchmark

Build rows are measured by sh test.sh (characters / 4, request only). The old format is packed with greedy boxes.

| Build (one request each) | Blocks | Old build tool | edit |
| --- | --- | --- | --- |
| small house | 145 | 69 | 18 |
| tower with cone roof | 591 | 159 | 18 |
| glass dome r=8 | 546 | 348 | 6 |
| hollow pyramid r=10 | 802 | 160 | 8 |
| flat 21x21 floor | 441 | 15 | 7 |

## Chores (estimated call counts, not measured)

| Job | Before | Now |
| --- | --- | --- |
| mine 10 diamonds and bring them home | 4 or more | 1, plus waits |
| harvest, replant and store | 5 or more | 1 |
| fight a player | not practical | 1 |
