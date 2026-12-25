# Supplementary material

Supplement to *"Ask Before You Grow: A Model-Wide Memory Budget for Streaming Tree Ensembles"*. The paper refers to the items below as **S1–S10**.
All tables are computed from the result files of the experiments.

**Conventions.** *Stock* is the unchanged learner of the library. Differences in AUC, G-mean and minority recall are to stock on the same stream and seed; a value per stream is the median over the seeds (five for ensembles, one for the single tree), and a value over streams is the median of these. Budgets are 50%, 25% and 10% of stock's peak size on the stream. *Time* is learning time relative to stock. *Over* counts runs or streams in which a measurement of the true model size exceeded the budget.
The four wake rules of the paper are *eager*, *reserved*, *selective*, and *reserved and selective*; unless a table says otherwise, "ours" is the reserved wake. MB = 10^6 bytes.

## S1. Streams and reference sizes (paper: Section 6, Table 2)

Peak size of the stock learner in River (MB, median over seeds), from which River's budgets are taken, and learning time of stock (s).

| Stream | ARF: size (MB) | ARF: time (s) | Bagging: size (MB) | Bagging: time (s) | Single tree: size (MB) | Single tree: time (s) |
|:--|--:|--:|--:|--:|--:|--:|
| Covertype | 14.27 | 134 | 33.86 | 298 | 2.24 | 26 |
| KDDCup | 4.78 | 113 | 121.05 | 206 | 19.00 | 20 |
| Poker | 6.58 | 123 | 55.16 | 86 | 5.70 | 7 |
| Insects | 184.57 | 321 | 236.08 | 241 | 25.28 | 14 |
| Census | 48.14 | 140 | 282.25 | 229 | 18.80 | 19 |
| CreditCard | 1.89 | 115 | 1.76 | 98 | 0.11 | 6 |
| GMSC | 272.88 | 276 | 32.81 | 37 | 3.26 | 3 |
| PAKDD | 244.45 | 57 | 26.92 | 25 | 2.60 | 2 |
| Electricity | 24.60 | 27 | 18.03 | 12 | 1.58 | 1 |
| ClickPrediction | 1,425.11 | 2,016 | 2,750.03 | 748 | 178.56 | 21 |
| AmazonEmployee | 256.61 | 133 | 463.46 | 151 | 65.03 | 5 |
| Spam | 4.21 | 8 | 20.11 | 66 | 1.91 | 4 |
| Twitter | 8.22 | 6 | 8.50 | 3 | 0.81 | 0 |

The reference sizes of MOA are in S2 (column "MB", left of the arrow).

## S2. Without a budget: our storage against stock, per stream (paper: Section 7.1, Table 3)

**MOA.** Peak size and learning time relative to stock, and the two sizes in MB. AUC and G-mean equal stock to four decimals in all 187 runs with a stock run of the same seed. "–": no completed stock run of the same seeds to compare with (stock ARF does not complete AmazonEmployee within a heap of 24 GB; ClickPrediction is described below the table).

| Stream | size ARF | size OOB | size UOB | size single tree | time ARF | time OOB | time UOB | MB ARF | MB OOB | MB UOB |
|:--|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| Covertype | 0.13 | 0.12 | 0.13 | 0.14 | 0.93 | 0.79 | 0.76 | 128.5 → 16.7 | 6.0 → 0.8 | 4.2 → 0.5 |
| KDDCup | 0.16 | 0.11 | 0.11 | 0.12 | 1.04 | 0.74 | 0.66 | 69.6 → 11.2 | 15.8 → 1.8 | 15.0 → 1.7 |
| Poker | 0.33 | 0.22 | 0.23 | 0.23 | 0.36 | 0.50 | 0.61 | 50.3 → 16.7 | 13.2 → 2.9 | 6.8 → 1.6 |
| Insects | 0.16 | 0.14 | 0.14 | 0.14 | 0.29 | 0.68 | 0.71 | 571.4 → 91.4 | 39.9 → 5.5 | 21.6 → 3.0 |
| Census | 0.29 | 0.26 | 0.27 | 0.30 | 0.25 | 0.56 | 0.57 | 514.6 → 150.1 | 80.6 → 21.2 | 40.7 → 10.8 |
| CreditCard | 0.15 | 0.12 | 0.24 | 0.12 | 0.92 | 1.12 | 1.29 | 101.2 → 15.2 | 6.8 → 0.8 | 0.6 → 0.1 |
| GMSC | 0.26 | 0.20 | 0.31 | 0.21 | 0.40 | 0.62 | 1.00 | 374.9 → 97.0 | 4.8 → 1.0 | 0.5 → 0.1 |
| PAKDD | 0.20 | 0.17 | 0.21 | 0.18 | 0.28 | 0.58 | 0.71 | 548.9 → 112.4 | 4.6 → 0.8 | 1.0 → 0.2 |
| Electricity | 0.36 | 0.24 | 0.24 | 0.21 | 0.30 | 0.39 | 0.64 | 25.9 → 9.3 | 2.5 → 0.6 | 1.6 → 0.4 |
| AmazonEmployee | – | 0.02 | 0.03 | 0.02 | – | 0.01 | 0.01 | – | 3,175.6 → 65.1 | 782.6 → 20.5 |
| Spam | 0.15 | 0.15 | 0.17 | 0.42 | 0.59 | 0.63 | 0.73 | 471.4 → 71.8 | 8.9 → 1.4 | 5.9 → 1.0 |
| Twitter | 0.19 | 0.20 | 0.38 | 0.29 | 0.26 | 0.46 | 0.80 | 63.5 → 11.9 | 1.0 → 0.2 | 0.2 → 0.1 |

Runs without a stock reference, our storage without a budget (median over seeds): AmazonEmployee ARF completes with a peak of 9,826 MB (AUC .725, G-mean .535); ClickPrediction OOB 413 MB (AUC .580, G-mean .520), UOB 78 MB (AUC .592, G-mean .570), single tree 18 MB (AUC .575, G-mean .278). ClickPrediction ARF does not complete within 24 GB (all five seeds stop near 18 GB at about 18,250 of 39,948 records).

Stock MOA on ClickPrediction (seed 1009, heap 24 GB): the single tree completes with a peak of 4,038 MB (832 s) and UOB with 22,470 MB (1,030 s), each with the same AUC, G-mean and recall as our storage without a budget on that seed (single tree .5750 / .2776 / .0792; UOB .5909 / .5707 / .4924). OOB exhausts the heap at record 13,500 (25.3 GB at the last size check). ARF reaches 2.1 GB after 250 records, which take 3.8 hours, and 16.1 GB after 1,000 records, and then exhausts the heap. In each failing case the heap was exhausted during a measurement of the model size.

**River.** Peak size and learning time relative to stock are in Table 3 of the paper. AUC, G-mean, recall and the number of splits equal stock in all 143 runs.

## S3. The four wake rules against stock (paper: Section 7.2, Figure 3)

**MOA.** Difference to stock (median over 12 streams; ClickPrediction is in S7) and time relative to stock.

| Learner | Budget | Wake rule | AUC | G-mean | Recall | worst stream, AUC | worst stream, G-mean | Time |
|:--|:--|:--|--:|--:|--:|--:|--:|--:|
| ARF (100 trees) | 50% | Eager | 0.000 | 0.000 | 0.000 | −0.003 | −0.074 | 0.47 |
| ARF (100 trees) | 50% | Reserved | 0.000 | 0.000 | 0.000 | −0.005 | −0.078 | 0.46 |
| ARF (100 trees) | 50% | Selective | 0.000 | 0.000 | 0.000 | −0.004 | −0.070 | 0.46 |
| ARF (100 trees) | 50% | Reserved and selective | 0.000 | 0.000 | 0.000 | −0.004 | −0.076 | 0.45 |
| ARF (100 trees) | 25% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | −0.107 | 0.48 |
| ARF (100 trees) | 25% | Reserved | 0.000 | 0.000 | 0.000 | −0.001 | −0.125 | 0.45 |
| ARF (100 trees) | 25% | Selective | 0.000 | 0.000 | 0.000 | −0.001 | −0.116 | 0.47 |
| ARF (100 trees) | 25% | Reserved and selective | 0.000 | 0.000 | 0.000 | −0.001 | −0.120 | 0.45 |
| ARF (100 trees) | 10% | Eager | −0.003 | −0.007 | −0.004 | −0.018 | −0.180 | 0.40 |
| ARF (100 trees) | 10% | Reserved | 0.000 | −0.001 | −0.001 | −0.015 | −0.191 | 0.39 |
| ARF (100 trees) | 10% | Selective | −0.001 | −0.003 | −0.002 | −0.018 | −0.158 | 0.40 |
| ARF (100 trees) | 10% | Reserved and selective | 0.000 | −0.001 | −0.001 | −0.014 | −0.183 | 0.39 |
| OOB (10 trees) | 50% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.84 |
| OOB (10 trees) | 50% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.89 |
| OOB (10 trees) | 50% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.91 |
| OOB (10 trees) | 50% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.89 |
| OOB (10 trees) | 25% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.93 |
| OOB (10 trees) | 25% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.92 |
| OOB (10 trees) | 25% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.89 |
| OOB (10 trees) | 25% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.89 |
| OOB (10 trees) | 10% | Eager | 0.000 | −0.001 | −0.001 | −0.016 | −0.069 | 0.78 |
| OOB (10 trees) | 10% | Reserved | 0.000 | 0.000 | 0.000 | −0.022 | −0.058 | 0.78 |
| OOB (10 trees) | 10% | Selective | 0.000 | 0.000 | 0.000 | −0.023 | −0.059 | 0.79 |
| OOB (10 trees) | 10% | Reserved and selective | 0.000 | 0.000 | 0.000 | −0.030 | −0.063 | 0.80 |
| UOB (10 trees) | 50% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 1.18 |
| UOB (10 trees) | 50% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 1.12 |
| UOB (10 trees) | 50% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 1.13 |
| UOB (10 trees) | 50% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 1.12 |
| UOB (10 trees) | 25% | Eager | 0.000 | 0.000 | 0.000 | −0.231 | −0.203 | 1.03 |
| UOB (10 trees) | 25% | Reserved | 0.000 | 0.000 | 0.000 | −0.231 | −0.203 | 1.06 |
| UOB (10 trees) | 25% | Selective | 0.000 | 0.000 | 0.000 | −0.231 | −0.203 | 1.08 |
| UOB (10 trees) | 25% | Reserved and selective | 0.000 | 0.000 | 0.000 | −0.231 | −0.203 | 1.03 |
| UOB (10 trees) | 10% | Eager | −0.001 | −0.006 | 0.000 | −0.277 | −0.563 | 0.92 |
| UOB (10 trees) | 10% | Reserved | 0.000 | −0.005 | −0.001 | −0.277 | −0.563 | 0.89 |
| UOB (10 trees) | 10% | Selective | 0.000 | −0.004 | 0.000 | −0.277 | −0.563 | 0.88 |
| UOB (10 trees) | 10% | Reserved and selective | 0.000 | −0.005 | 0.000 | −0.277 | −0.563 | 0.89 |
| Single tree | 50% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.41 |
| Single tree | 50% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.39 |
| Single tree | 50% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.40 |
| Single tree | 50% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0.40 |
| Single tree | 25% | Eager | 0.000 | 0.000 | 0.000 | −0.185 | −0.204 | 0.40 |
| Single tree | 25% | Reserved | 0.000 | 0.000 | 0.000 | −0.185 | −0.204 | 0.42 |
| Single tree | 25% | Selective | 0.000 | 0.000 | 0.000 | −0.185 | −0.204 | 0.39 |
| Single tree | 25% | Reserved and selective | 0.000 | 0.000 | 0.000 | −0.185 | −0.204 | 0.40 |
| Single tree | 10% | Eager | −0.001 | −0.002 | −0.001 | −0.185 | −0.204 | 0.38 |
| Single tree | 10% | Reserved | −0.001 | −0.005 | −0.003 | −0.185 | −0.204 | 0.34 |
| Single tree | 10% | Selective | −0.001 | −0.009 | −0.002 | −0.185 | −0.204 | 0.38 |
| Single tree | 10% | Reserved and selective | −0.001 | −0.007 | −0.003 | −0.185 | −0.204 | 0.37 |

Leaves frozen and woken per run at the 10% budget (median over streams of the median over seeds; runs with a budget below the floor left out).

| Learner | Eager: frozen / woken | Reserved: frozen / woken | Selective: frozen / woken | Reserved and selective: frozen / woken |
|:--|--:|--:|--:|--:|
| ARF (100 trees) | 209,239 / 161,615 | 77,450 / 38,004 | 157,990 / 115,278 | 73,397 / 38,594 |
| OOB (10 trees) | 378 / 250 | 232 / 26 | 216 / 20 | 216 / 12 |
| UOB (10 trees) | 148 / 108 | 88 / 11 | 108 / 24 | 90 / 5 |
| Single tree | 62 / 40 | 37 / 6 | 58 / 24 | 37 / 6 |

**River.** Difference to stock (median over 13 streams), runs over budget, largest size relative to the budget, and time relative to stock.

| Learner | Budget | Wake rule | AUC | G-mean | Recall | worst stream, AUC | worst stream, G-mean | Over | Peak / budget | Time |
|:--|:--|:--|--:|--:|--:|--:|--:|--:|--:|--:|
| ARF (10 trees) | 50% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.65 | 0.87 |
| ARF (10 trees) | 50% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.65 | 0.78 |
| ARF (10 trees) | 50% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.65 | 0.83 |
| ARF (10 trees) | 50% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.65 | 0.89 |
| ARF (10 trees) | 25% | Eager | 0.000 | 0.000 | 0.000 | −0.002 | −0.004 | 0/65 | 0.95 | 0.91 |
| ARF (10 trees) | 25% | Reserved | 0.000 | 0.000 | 0.000 | −0.001 | −0.001 | 0/65 | 0.95 | 0.85 |
| ARF (10 trees) | 25% | Selective | 0.000 | 0.000 | 0.000 | −0.001 | 0.000 | 0/65 | 0.95 | 0.83 |
| ARF (10 trees) | 25% | Reserved and selective | 0.000 | 0.000 | 0.000 | −0.001 | −0.001 | 0/65 | 0.95 | 0.88 |
| ARF (10 trees) | 10% | Eager | −0.001 | 0.000 | 0.000 | −0.061 | −0.330 | 0/65 | 0.93 | 0.83 |
| ARF (10 trees) | 10% | Reserved | 0.000 | 0.000 | 0.000 | −0.084 | −0.370 | 0/65 | 0.93 | 0.76 |
| ARF (10 trees) | 10% | Selective | 0.000 | 0.000 | 0.000 | −0.064 | −0.423 | 0/65 | 0.94 | 0.91 |
| ARF (10 trees) | 10% | Reserved and selective | 0.000 | −0.001 | 0.000 | −0.065 | −0.313 | 0/65 | 0.94 | 0.85 |
| Bagging (10 trees) | 50% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.29 | 0.91 |
| Bagging (10 trees) | 50% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.29 | 0.99 |
| Bagging (10 trees) | 50% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.29 | 0.83 |
| Bagging (10 trees) | 50% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.29 | 0.95 |
| Bagging (10 trees) | 25% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.59 | 0.91 |
| Bagging (10 trees) | 25% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.59 | 1.03 |
| Bagging (10 trees) | 25% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.59 | 0.95 |
| Bagging (10 trees) | 25% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/65 | 0.59 | 0.97 |
| Bagging (10 trees) | 10% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | −0.001 | 0/65 | 0.94 | 0.91 |
| Bagging (10 trees) | 10% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | −0.001 | 0/65 | 0.94 | 0.85 |
| Bagging (10 trees) | 10% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | −0.001 | 0/65 | 0.94 | 0.99 |
| Bagging (10 trees) | 10% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | −0.001 | 0/65 | 0.94 | 0.95 |
| Single tree | 50% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/13 | 0.40 | 1.09 |
| Single tree | 50% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/13 | 0.40 | 1.00 |
| Single tree | 50% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/13 | 0.40 | 1.17 |
| Single tree | 50% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/13 | 0.40 | 1.17 |
| Single tree | 25% | Eager | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/13 | 0.77 | 1.18 |
| Single tree | 25% | Reserved | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/13 | 0.77 | 1.14 |
| Single tree | 25% | Selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/13 | 0.77 | 1.27 |
| Single tree | 25% | Reserved and selective | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 | 0/13 | 0.77 | 1.25 |
| Single tree | 10% | Eager | 0.000 | 0.000 | 0.000 | −0.093 | −0.130 | 0/13 | 0.98 | 1.12 |
| Single tree | 10% | Reserved | 0.000 | 0.000 | 0.000 | −0.093 | −0.130 | 0/13 | 0.98 | 1.18 |
| Single tree | 10% | Selective | 0.000 | 0.000 | 0.000 | −0.093 | −0.130 | 0/13 | 0.98 | 1.27 |
| Single tree | 10% | Reserved and selective | 0.000 | 0.000 | 0.000 | −0.093 | −0.130 | 0/13 | 0.98 | 1.17 |

Leaves frozen and woken per run in River at the 10% budget (median over streams of the median over seeds), as for MOA above.

| Learner | Eager: frozen / woken | Reserved: frozen / woken | Selective: frozen / woken | Reserved and selective: frozen / woken |
|:--|--:|--:|--:|--:|
| ARF (10 trees) | 779 / 349 | 721 / 254 | 731 / 123 | 575 / 112 |
| Bagging (10 trees) | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| Single tree | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |

In most River cells the 10% budget does not bind, so the medians over streams are small or zero. Summed over the 13 streams and the three learners (median over seeds per stream): Eager 298,616 frozen / 98,017 woken; Reserved 321,000 frozen / 68,650 woken; Selective 286,837 frozen / 17,139 woken; Reserved and selective 286,824 frozen / 12,433 woken.

## S4. The other limits (paper: Section 7.3, Table 6 and Table 7, Figure 4)

The comparison of the paper uses the reserved wake. S3 gives the same columns for the other three rules: at 50% and 25% all four have a median difference of zero, and at 10% they differ from each other by at most .003 in AUC and .008 in G-mean. The comparison with the other limits below therefore reads the same for each rule.

**MOA.** *Over*: streams, of 12, with the budget exceeded.

| Learner | Budget | Method | AUC | G-mean | worst stream, AUC | worst stream, G-mean | Over | Time |
|:--|:--|:--|--:|--:|--:|--:|--:|--:|
| ARF (100 trees) | 50% | MOA limit | 0.000 | 0.000 | −0.008 | −0.091 | 11 | 6.24 |
| ARF (100 trees) | 50% | Leaf cap | 0.000 | −0.001 | −0.013 | −0.072 | 12 | 16.92 |
| ARF (100 trees) | 50% | Fewer trees | 0.000 | 0.000 | −0.005 | −0.002 | 12 | 0.48 |
| ARF (100 trees) | 25% | MOA limit | −0.001 | −0.001 | −0.010 | −0.125 | 12 | 3.30 |
| ARF (100 trees) | 25% | Leaf cap | −0.001 | −0.010 | −0.012 | −0.079 | 12 | 12.76 |
| ARF (100 trees) | 25% | Fewer trees | +0.001 | +0.001 | −0.016 | −0.004 | 12 | 0.23 |
| ARF (100 trees) | 10% | MOA limit | 0.000 | −0.006 | −0.011 | −0.171 | 12 | 1.93 |
| ARF (100 trees) | 10% | Leaf cap | −0.007 | −0.028 | −0.025 | −0.207 | 12 | 6.41 |
| ARF (100 trees) | 10% | Fewer trees | −0.002 | +0.001 | −0.036 | −0.008 | 12 | 0.09 |
| OOB (10 trees) | 50% | MOA limit | 0.000 | −0.001 | −0.006 | −0.042 | 9 | 8.65 |
| OOB (10 trees) | 50% | Leaf cap | 0.000 | 0.000 | −0.005 | −0.016 | 12 | 15.99 |
| OOB (10 trees) | 50% | Fewer trees | −0.006 | −0.003 | −0.012 | −0.008 | 7 | 0.50 |
| OOB (10 trees) | 25% | MOA limit | 0.000 | −0.003 | −0.022 | −0.059 | 9 | 4.51 |
| OOB (10 trees) | 25% | Leaf cap | −0.001 | −0.004 | −0.013 | −0.053 | 12 | 9.39 |
| OOB (10 trees) | 25% | Fewer trees | −0.021 | −0.011 | −0.044 | −0.099 | 2 | 0.24 |
| OOB (10 trees) | 10% | MOA limit | −0.002 | −0.021 | −0.188 | −0.510 | 8 | 1.74 |
| OOB (10 trees) | 10% | Leaf cap | −0.002 | −0.015 | −0.056 | −0.473 | 12 | 3.96 |
| OOB (10 trees) | 10% | Fewer trees | −0.046 | −0.016 | −0.092 | −0.071 | 12 | 0.15 |
| UOB (10 trees) | 50% | MOA limit | 0.000 | 0.000 | −0.212 | −0.162 | 9 | 2.78 |
| UOB (10 trees) | 50% | Leaf cap | 0.000 | −0.001 | −0.012 | −0.010 | 11 | 6.90 |
| UOB (10 trees) | 50% | Fewer trees | −0.008 | −0.002 | −0.016 | −0.006 | 7 | 0.55 |
| UOB (10 trees) | 25% | MOA limit | 0.000 | −0.010 | −0.212 | −0.162 | 9 | 1.73 |
| UOB (10 trees) | 25% | Leaf cap | −0.001 | −0.008 | −0.221 | −0.201 | 11 | 4.73 |
| UOB (10 trees) | 25% | Fewer trees | −0.021 | −0.003 | −0.052 | −0.042 | 1 | 0.27 |
| UOB (10 trees) | 10% | MOA limit | −0.026 | −0.074 | −0.529 | −0.899 | 8 | 0.95 |
| UOB (10 trees) | 10% | Leaf cap | −0.028 | −0.068 | −0.277 | −0.899 | 11 | 2.37 |
| UOB (10 trees) | 10% | Fewer trees | −0.043 | −0.011 | −0.178 | −0.151 | 10 | 0.16 |
| Single tree | 50% | MOA limit | 0.000 | −0.001 | −0.038 | −0.070 | 11 | 6.50 |
| Single tree | 50% | Leaf cap | 0.000 | −0.002 | −0.073 | −0.100 | 10 | 7.93 |
| Single tree | 25% | MOA limit | −0.005 | −0.009 | −0.073 | −0.101 | 10 | 4.22 |
| Single tree | 25% | Leaf cap | −0.006 | −0.015 | −0.185 | −0.204 | 11 | 4.90 |
| Single tree | 10% | MOA limit | −0.006 | −0.033 | −0.185 | −0.204 | 9 | 1.94 |
| Single tree | 10% | Leaf cap | −0.006 | −0.029 | −0.185 | −0.204 | 10 | 2.70 |

**River.** *Over*: runs over budget of all runs; for the leaf cap the size before its own enforcement counts.

| Learner | Budget | Method | AUC | G-mean | worst stream, AUC | worst stream, G-mean | Over | Peak / budget | Time |
|:--|:--|:--|--:|--:|--:|--:|--:|--:|--:|
| ARF (10 trees) | 50% | River limit | 0.000 | −0.002 | −0.004 | −0.012 | 47/65 | 1.53 | 1.51 |
| ARF (10 trees) | 50% | Leaf cap | −0.001 | −0.006 | −0.014 | −0.050 | 48/65 | 1.14 | 1.69 |
| ARF (10 trees) | 25% | River limit | 0.000 | −0.005 | −0.034 | −0.139 | 53/65 | 1.69 | 1.38 |
| ARF (10 trees) | 25% | Leaf cap | −0.001 | −0.009 | −0.008 | −0.062 | 45/65 | 1.22 | 1.63 |
| ARF (10 trees) | 10% | River limit | −0.001 | −0.021 | −0.220 | −0.428 | 59/65 | 2.00 | 1.11 |
| ARF (10 trees) | 10% | Leaf cap | −0.006 | −0.030 | −0.080 | −0.374 | 56/65 | 1.81 | 1.28 |
| Bagging (10 trees) | 50% | River limit | 0.000 | −0.001 | −0.009 | −0.010 | 11/65 | 1.01 | 2.29 |
| Bagging (10 trees) | 50% | Leaf cap | 0.000 | −0.001 | −0.011 | −0.020 | 44/65 | 1.16 | 2.62 |
| Bagging (10 trees) | 25% | River limit | 0.000 | −0.005 | −0.140 | −0.148 | 4/65 | 1.01 | 1.78 |
| Bagging (10 trees) | 25% | Leaf cap | 0.000 | −0.004 | −0.032 | −0.085 | 45/65 | 1.32 | 1.66 |
| Bagging (10 trees) | 10% | River limit | −0.004 | −0.010 | −0.153 | −0.860 | 5/65 | 1.01 | 0.77 |
| Bagging (10 trees) | 10% | Leaf cap | −0.001 | −0.012 | −0.045 | −0.105 | 42/65 | 1.18 | 0.84 |
| Single tree | 50% | River limit | 0.000 | −0.002 | −0.027 | −0.063 | 10/13 | 1.01 | 3.07 |
| Single tree | 50% | Leaf cap | 0.000 | −0.006 | −0.025 | −0.062 | 4/13 | 1.01 | 3.47 |
| Single tree | 25% | River limit | −0.002 | −0.012 | −0.094 | −0.131 | 10/13 | 1.07 | 2.03 |
| Single tree | 25% | Leaf cap | −0.001 | −0.007 | −0.094 | −0.131 | 5/13 | 1.03 | 1.83 |
| Single tree | 10% | River limit | −0.015 | −0.018 | −0.111 | −0.845 | 5/13 | 1.06 | 0.90 |
| Single tree | 10% | Leaf cap | −0.007 | −0.026 | −0.111 | −0.845 | 3/13 | 1.05 | 1.37 |

## S5. Per-stream results under a budget, reserved wake (paper: Section 7.3)

Each cell: difference to stock in AUC / G-mean. "(floor)": the budget is below the floor and was exceeded.

**MOA.**

ARF (100 trees)

| Stream | 50% | 25% | 10% |
|:--|--:|--:|--:|
| Covertype | 0.000 / 0.000 | 0.000 / 0.000 | −0.001 / 0.000 |
| KDDCup | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Poker | 0.000 / 0.000 | −0.001 / −0.003 | −0.015 / −0.068 |
| Insects | 0.000 / 0.000 | 0.000 / 0.000 | +0.004 / +0.001 |
| Census | 0.000 / 0.000 | 0.000 / 0.000 | +0.001 / −0.017 |
| CreditCard | 0.000 / 0.000 | 0.000 / 0.000 | −0.004 / −0.001 |
| GMSC | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / +0.001 |
| PAKDD | 0.000 / 0.000 | 0.000 / 0.000 | −0.001 / −0.006 |
| Electricity | 0.000 / 0.000 | +0.001 / 0.000 | −0.008 / −0.019 |
| ClickPrediction | – | – | – |
| AmazonEmployee | −0.005 / −0.078 | −0.001 / −0.125 | −0.001 / −0.191 |
| Spam | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / −0.001 |
| Twitter | 0.000 / 0.000 | 0.000 / 0.000 | +0.002 / +0.021 |

OOB (10 trees)

| Stream | 50% | 25% | 10% |
|:--|--:|--:|--:|
| Covertype | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| KDDCup | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Poker | 0.000 / 0.000 | 0.000 / 0.000 | −0.014 / −0.045 |
| Insects | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Census | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / −0.001 |
| CreditCard | 0.000 / 0.000 | 0.000 / 0.000 | −0.002 / 0.000 |
| GMSC | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| PAKDD | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Electricity | 0.000 / 0.000 | 0.000 / 0.000 | −0.022 / −0.033 |
| ClickPrediction | 0.000 / 0.000 | 0.000 / 0.000 | −0.002 / +0.002 |
| AmazonEmployee | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Spam | 0.000 / 0.000 | 0.000 / 0.000 | −0.002 / 0.000 |
| Twitter | 0.000 / 0.000 | 0.000 / 0.000 | −0.009 / −0.058 |

UOB (10 trees)

| Stream | 50% | 25% | 10% |
|:--|--:|--:|--:|
| Covertype | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| KDDCup | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Poker | 0.000 / 0.000 | 0.000 / 0.000 | −0.017 / −0.058 |
| Insects | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Census | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / −0.001 |
| CreditCard | 0.000 / 0.000 | 0.000 / 0.000 | −0.012 / −0.017 |
| GMSC | 0.000 / 0.000 | 0.000 / −0.001 | −0.277 / −0.563 (floor) |
| PAKDD | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / −0.001 |
| Electricity | 0.000 / 0.000 | 0.000 / 0.000 | −0.028 / −0.039 |
| ClickPrediction | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| AmazonEmployee | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Spam | 0.000 / 0.000 | 0.000 / 0.000 | +0.003 / −0.009 |
| Twitter | 0.000 / 0.000 | −0.231 / −0.203 (floor) | −0.231 / −0.203 (floor) |

Single tree

| Stream | 50% | 25% | 10% |
|:--|--:|--:|--:|
| Covertype | 0.000 / 0.000 | 0.000 / 0.000 | +0.001 / 0.000 |
| KDDCup | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Poker | 0.000 / 0.000 | 0.000 / 0.000 | −0.039 / −0.042 |
| Insects | 0.000 / 0.000 | 0.000 / 0.000 | −0.002 / 0.000 |
| Census | 0.000 / 0.000 | 0.000 / 0.000 | −0.001 / −0.013 |
| CreditCard | 0.000 / 0.000 | 0.000 / 0.000 | −0.004 / 0.000 |
| GMSC | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / −0.009 |
| PAKDD | 0.000 / 0.000 | 0.000 / 0.000 | +0.001 / −0.014 |
| Electricity | 0.000 / 0.000 | 0.000 / 0.000 | +0.003 / −0.001 |
| ClickPrediction | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| AmazonEmployee | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Spam | 0.000 / 0.000 | −0.185 / −0.204 (floor) | −0.185 / −0.204 (floor) |
| Twitter | 0.000 / 0.000 | +0.002 / −0.002 | −0.073 / −0.120 (floor) |

**River.**

ARF (10 trees)

| Stream | 50% | 25% | 10% |
|:--|--:|--:|--:|
| Covertype | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| KDDCup | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Poker | 0.000 / 0.000 | 0.000 / 0.000 | −0.004 / −0.018 |
| Insects | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Census | 0.000 / 0.000 | 0.000 / 0.000 | −0.001 / −0.001 |
| CreditCard | 0.000 / 0.000 | 0.000 / 0.000 | −0.084 / −0.370 |
| GMSC | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| PAKDD | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / −0.001 |
| Electricity | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| ClickPrediction | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| AmazonEmployee | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / −0.020 |
| Spam | 0.000 / 0.000 | −0.001 / −0.001 | −0.025 / −0.053 |
| Twitter | 0.000 / 0.000 | 0.000 / 0.000 | −0.002 / 0.000 |

Bagging (10 trees)

| Stream | 50% | 25% | 10% |
|:--|--:|--:|--:|
| Covertype | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| KDDCup | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Poker | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Insects | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Census | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| CreditCard | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| GMSC | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| PAKDD | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Electricity | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| ClickPrediction | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| AmazonEmployee | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / −0.001 |
| Spam | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Twitter | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |

Single tree

| Stream | 50% | 25% | 10% |
|:--|--:|--:|--:|
| Covertype | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| KDDCup | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Poker | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Insects | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Census | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| CreditCard | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| GMSC | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| PAKDD | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| Electricity | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |
| ClickPrediction | 0.000 / 0.000 | 0.000 / 0.000 | +0.006 / −0.051 |
| AmazonEmployee | 0.000 / 0.000 | 0.000 / 0.000 | +0.004 / −0.005 |
| Spam | 0.000 / 0.000 | 0.000 / 0.000 | −0.093 / −0.130 |
| Twitter | 0.000 / 0.000 | 0.000 / 0.000 | 0.000 / 0.000 |

In MOA the reference on AmazonEmployee with ARF is our storage without a budget, since stock does not complete the stream; ClickPrediction in MOA has no reference for ARF and is in S7.

## S6. Runs over budget (paper: Section 7.3)

**MOA, ours.** 2,496 runs with a budget (four wake rules); 72 had a budget below the floor, and exactly these exceeded it:

| Learner | Stream | Budget | Runs (4 rules × seeds) | Largest size / budget |
|:--|:--|:--|--:|--:|
| Single tree | Spam | 10% | 4 | 3.28 |
| Single tree | Spam | 25% | 4 | 1.31 |
| Single tree | Twitter | 10% | 4 | 1.37 |
| UOB (10 trees) | GMSC | 10% | 20 | 1.23 |
| UOB (10 trees) | Twitter | 10% | 20 | 2.94 |
| UOB (10 trees) | Twitter | 25% | 20 | 1.19 |

In the other 2,424 runs no measurement exceeded the budget; the largest size was 1.000 of the budget, and the measured size was never above the count.

**River, ours.** 1,716 runs with a budget; 0 exceeded it; largest size 0.976 of the budget.

**River, other limits, per stream** (runs over budget of all runs with that method on the stream, three budgets; largest size relative to the budget).

| Stream | ARF: River limit | ARF: leaf cap | Bagging: River limit | Bagging: leaf cap | Single tree: River limit | Single tree: leaf cap |
|:--|--:|--:|--:|--:|--:|--:|
| Covertype | 14/15 (1.69) | 5/15 (1.03) | 0/15 (0.97) | 3/15 (1.18) | 0/3 (0.97) | 0/3 (0.97) |
| KDDCup | 6/15 (1.29) | 5/15 (1.59) | 4/15 (1.01) | 5/15 (1.01) | 2/3 (1.02) | 0/3 (1.00) |
| Poker | 14/15 (1.70) | 15/15 (1.50) | 4/15 (1.00) | 14/15 (1.02) | 3/3 (1.01) | 3/3 (1.02) |
| Insects | 14/15 (1.51) | 15/15 (1.04) | 7/15 (1.01) | 15/15 (1.01) | 2/3 (1.01) | 1/3 (1.01) |
| Census | 11/15 (1.68) | 12/15 (1.20) | 0/15 (1.00) | 15/15 (1.02) | 3/3 (1.07) | 0/3 (1.00) |
| CreditCard | 8/15 (1.23) | 15/15 (1.81) | 0/15 (0.22) | 5/15 (1.32) | 0/3 (0.30) | 0/3 (0.30) |
| GMSC | 15/15 (1.46) | 15/15 (1.01) | 0/15 (0.99) | 12/15 (1.01) | 2/3 (1.01) | 1/3 (1.00) |
| PAKDD | 15/15 (1.70) | 15/15 (1.01) | 0/15 (1.00) | 13/15 (1.08) | 2/3 (1.01) | 0/3 (0.97) |
| Electricity | 15/15 (1.72) | 15/15 (1.31) | 0/15 (0.99) | 15/15 (1.08) | 3/3 (1.01) | 1/3 (1.03) |
| ClickPrediction | 13/15 (1.40) | 15/15 (1.14) | 5/15 (1.01) | 15/15 (1.03) | 3/3 (1.06) | 3/3 (1.05) |
| AmazonEmployee | 11/15 (2.00) | 15/15 (1.77) | 0/15 (0.99) | 15/15 (1.05) | 3/3 (1.06) | 3/3 (1.04) |
| Spam | 8/15 (1.29) | 1/15 (1.00) | 0/15 (0.95) | 1/15 (1.00) | 0/3 (0.54) | 0/3 (0.93) |
| Twitter | 15/15 (1.58) | 6/15 (1.22) | 0/15 (0.98) | 3/15 (1.02) | 2/3 (1.01) | 0/3 (0.51) |

## S7. ClickPrediction in MOA (paper: Section 7.3)

ARF with 100 trees has no unbounded reference on this stream: neither stock nor our storage without a budget completes it within 24 GB. Under a budget every run completes. Values are the median over seeds; "peak" is the largest size relative to the budget.

Notes to the ClickPrediction table of the paper. Stock was run with one seed (1009) on this stream; our method with five (medians). The budgets are 50%, 25% and 10% of the size of the stock model at its first measurement above 1 GB: 1,029 MB for the single tree, 1,069 MB for UOB, 1,291 MB for OOB and 2,063 MB for ARF. Where stock completes (single tree, UOB), our storage without a budget gives the same AUC and G-mean on that seed.

| Learner | Budget | Wake rule | Budget (MB) | AUC | G-mean | Recall | Peak | Time (s) |
|:--|:--|:--|--:|--:|--:|--:|--:|--:|
| ARF (100 trees) | 50% | Eager | 1,031.4 | 0.579 | 0.336 | 0.121 | 1.00 | 490.9 |
| ARF (100 trees) | 50% | Reserved | 1,031.4 | 0.578 | 0.339 | 0.122 | 1.00 | 384.3 |
| ARF (100 trees) | 50% | Selective | 1,031.4 | 0.578 | 0.335 | 0.120 | 1.00 | 528.2 |
| ARF (100 trees) | 50% | Reserved and selective | 1,031.4 | 0.578 | 0.335 | 0.120 | 1.00 | 409.2 |
| ARF (100 trees) | 25% | Eager | 515.7 | 0.575 | 0.331 | 0.117 | 1.00 | 272.3 |
| ARF (100 trees) | 25% | Reserved | 515.7 | 0.578 | 0.330 | 0.116 | 1.00 | 193.4 |
| ARF (100 trees) | 25% | Selective | 515.7 | 0.575 | 0.334 | 0.119 | 1.00 | 279.5 |
| ARF (100 trees) | 25% | Reserved and selective | 515.7 | 0.578 | 0.334 | 0.118 | 1.00 | 202.2 |
| ARF (100 trees) | 10% | Eager | 206.3 | 0.576 | 0.293 | 0.090 | 1.00 | 92.1 |
| ARF (100 trees) | 10% | Reserved | 206.3 | 0.576 | 0.298 | 0.093 | 1.00 | 79.8 |
| ARF (100 trees) | 10% | Selective | 206.3 | 0.574 | 0.296 | 0.092 | 1.00 | 87.6 |
| ARF (100 trees) | 10% | Reserved and selective | 206.3 | 0.576 | 0.298 | 0.093 | 1.00 | 80.1 |
| OOB (10 trees) | 50% | Eager | 645.7 | 0.580 | 0.520 | 0.338 | 0.72 | 14.2 |
| OOB (10 trees) | 50% | Reserved | 645.7 | 0.580 | 0.520 | 0.338 | 0.72 | 14.4 |
| OOB (10 trees) | 50% | Selective | 645.7 | 0.580 | 0.520 | 0.338 | 0.72 | 14.0 |
| OOB (10 trees) | 50% | Reserved and selective | 645.7 | 0.580 | 0.520 | 0.338 | 0.72 | 13.8 |
| OOB (10 trees) | 25% | Eager | 322.8 | 0.581 | 0.520 | 0.338 | 0.99 | 14.3 |
| OOB (10 trees) | 25% | Reserved | 322.8 | 0.581 | 0.520 | 0.338 | 0.99 | 14.1 |
| OOB (10 trees) | 25% | Selective | 322.8 | 0.581 | 0.520 | 0.338 | 0.99 | 14.5 |
| OOB (10 trees) | 25% | Reserved and selective | 322.8 | 0.581 | 0.520 | 0.338 | 0.99 | 14.2 |
| OOB (10 trees) | 10% | Eager | 129.1 | 0.578 | 0.523 | 0.350 | 1.00 | 13.4 |
| OOB (10 trees) | 10% | Reserved | 129.1 | 0.578 | 0.523 | 0.350 | 1.00 | 13.5 |
| OOB (10 trees) | 10% | Selective | 129.1 | 0.578 | 0.523 | 0.350 | 1.00 | 13.6 |
| OOB (10 trees) | 10% | Reserved and selective | 129.1 | 0.578 | 0.523 | 0.350 | 1.00 | 13.3 |
| UOB (10 trees) | 50% | Eager | 534.6 | 0.592 | 0.570 | 0.492 | 0.15 | 11.1 |
| UOB (10 trees) | 50% | Reserved | 534.6 | 0.592 | 0.570 | 0.492 | 0.15 | 11.3 |
| UOB (10 trees) | 50% | Selective | 534.6 | 0.592 | 0.570 | 0.492 | 0.15 | 11.0 |
| UOB (10 trees) | 50% | Reserved and selective | 534.6 | 0.592 | 0.570 | 0.492 | 0.15 | 11.2 |
| UOB (10 trees) | 25% | Eager | 267.3 | 0.592 | 0.570 | 0.492 | 0.30 | 10.9 |
| UOB (10 trees) | 25% | Reserved | 267.3 | 0.592 | 0.570 | 0.492 | 0.30 | 11.0 |
| UOB (10 trees) | 25% | Selective | 267.3 | 0.592 | 0.570 | 0.492 | 0.30 | 11.0 |
| UOB (10 trees) | 25% | Reserved and selective | 267.3 | 0.592 | 0.570 | 0.492 | 0.30 | 11.0 |
| UOB (10 trees) | 10% | Eager | 106.9 | 0.592 | 0.570 | 0.492 | 0.75 | 10.9 |
| UOB (10 trees) | 10% | Reserved | 106.9 | 0.592 | 0.570 | 0.492 | 0.75 | 10.8 |
| UOB (10 trees) | 10% | Selective | 106.9 | 0.592 | 0.570 | 0.492 | 0.75 | 11.0 |
| UOB (10 trees) | 10% | Reserved and selective | 106.9 | 0.592 | 0.570 | 0.492 | 0.75 | 10.8 |
| Single tree | 50% | Eager | 514.5 | 0.575 | 0.278 | 0.079 | 0.03 | 6.8 |
| Single tree | 50% | Reserved | 514.5 | 0.575 | 0.278 | 0.079 | 0.03 | 6.8 |
| Single tree | 50% | Selective | 514.5 | 0.575 | 0.278 | 0.079 | 0.03 | 6.7 |
| Single tree | 50% | Reserved and selective | 514.5 | 0.575 | 0.278 | 0.079 | 0.03 | 6.7 |
| Single tree | 25% | Eager | 257.3 | 0.575 | 0.278 | 0.079 | 0.07 | 6.8 |
| Single tree | 25% | Reserved | 257.3 | 0.575 | 0.278 | 0.079 | 0.07 | 6.7 |
| Single tree | 25% | Selective | 257.3 | 0.575 | 0.278 | 0.079 | 0.07 | 6.9 |
| Single tree | 25% | Reserved and selective | 257.3 | 0.575 | 0.278 | 0.079 | 0.07 | 6.9 |
| Single tree | 10% | Eager | 102.9 | 0.575 | 0.278 | 0.079 | 0.17 | 6.2 |
| Single tree | 10% | Reserved | 102.9 | 0.575 | 0.278 | 0.079 | 0.17 | 5.9 |
| Single tree | 10% | Selective | 102.9 | 0.575 | 0.278 | 0.079 | 0.17 | 5.9 |
| Single tree | 10% | Reserved and selective | 102.9 | 0.575 | 0.278 | 0.079 | 0.17 | 5.9 |

## S8. Sizing: leaf, floor and what a budget buys (paper: Section 4.6, Table 10)

**MOA.** Size of one learning leaf (block of the paper's Eq. (4) plus MOA's leaf object; for ARF with the 60% of the attributes that MOA's default draws per leaf), the floor (median over runs, kB), the 10% budget as a multiple of the floor, and the learning leaves the budget leaves room for at 10 / 25 / 50%. Lists of many-valued attributes come on top of the leaf size (AmazonEmployee, ClickPrediction, Census, KDDCup).

| Learner | Stream | Leaf (B) | Floor (kB) | 10% budget / floor | Leaves at 10 / 25 / 50% |
|:--|:--|--:|--:|--:|--:|
| ARF (100 trees) | Covertype | 2,456 | 1,458 | 8.83 | 4,640 / 12,487 / 25,569 |
| ARF (100 trees) | KDDCup | 2,064 | 1,641 | 3.69 | 2,051 / 6,234 / 13,266 |
| ARF (100 trees) | Poker | 680 | 1,647 | 2.19 | 3,019 / 11,526 / 25,387 |
| ARF (100 trees) | Insects | 1,616 | 1,483 | 19.27 | 17,565 / 45,405 / 91,722 |
| ARF (100 trees) | Census | 2,384 | 1,608 | 13.32 | 8,715 / 22,885 / 46,438 |
| ARF (100 trees) | CreditCard | 1,480 | 1,378 | 7.12 | 5,788 / 15,909 / 32,742 |
| ARF (100 trees) | GMSC | 640 | 1,575 | 24.96 | 56,238 / 143,969 / 290,438 |
| ARF (100 trees) | PAKDD | 1,192 | 1,450 | 37.01 | 43,615 / 110,849 / 222,915 |
| ARF (100 trees) | Electricity | 632 | 1,544 | 1.48 | 1,171 / 6,620 / 15,711 |
| ARF (100 trees) | ClickPrediction | 640 | 9,904 | 21.05 | 306,989 / 790,236 / 1,595,982 |
| ARF (100 trees) | AmazonEmployee | 440 | 2,438 | 105.64 | 579,769 / 1,457,796 / 2,920,932 |
| ARF (100 trees) | Spam | 12,824 | 1,519 | 30.01 | 3,521 / 8,989 / 18,095 |
| ARF (100 trees) | Twitter | 1,480 | 1,492 | 3.92 | 2,854 / 8,543 / 18,121 |
| OOB (10 trees) | Covertype | 3,696 | 61 | 9.09 | 134 / 360 / 737 |
| OOB (10 trees) | KDDCup | 2,800 | 66 | 24.00 | 542 / 1,391 / 2,807 |
| OOB (10 trees) | Poker | 880 | 59 | 22.69 | 1,466 / 3,768 / 7,603 |
| OOB (10 trees) | Insects | 2,352 | 59 | 67.58 | 1,673 / 4,221 / 8,468 |
| OOB (10 trees) | Census | 3,344 | 87 | 93.12 | 2,385 / 6,001 / 12,029 |
| OOB (10 trees) | CreditCard | 2,160 | 59 | 12.39 | 310 / 816 / 1,660 |
| OOB (10 trees) | GMSC | 880 | 57 | 8.62 | 491 / 1,324 / 2,714 |
| OOB (10 trees) | PAKDD | 1,568 | 63 | 8.25 | 293 / 792 / 1,624 |
| OOB (10 trees) | Electricity | 800 | 58 | 5.16 | 299 / 856 / 1,784 |
| OOB (10 trees) | ClickPrediction | 688 | 8,394 | 15.38 | 175,490 / 457,028 / 926,258 |
| OOB (10 trees) | AmazonEmployee | 416 | 1,002 | 123.36 | 294,807 / 740,631 / 1,483,672 |
| OOB (10 trees) | Spam | 16,208 | 293 | 3.01 | 36 / 118 / 254 |
| OOB (10 trees) | Twitter | 2,160 | 60 | 1.48 | 13 / 74 / 176 |
| UOB (10 trees) | Covertype | 3,696 | 61 | 6.87 | 97 / 268 / 553 |
| UOB (10 trees) | KDDCup | 2,800 | 66 | 23.20 | 524 / 1,344 / 2,712 |
| UOB (10 trees) | Poker | 880 | 59 | 11.88 | 736 / 1,940 / 3,949 |
| UOB (10 trees) | Insects | 2,352 | 59 | 36.22 | 885 / 2,250 / 4,526 |
| UOB (10 trees) | Census | 3,344 | 87 | 47.00 | 1,191 / 3,016 / 6,058 |
| UOB (10 trees) | CreditCard | 2,160 | 59 | 1.63 | 17 / 84 / 195 |
| UOB (10 trees) | GMSC | 880 | 57 | 0.88 | 0 / 72 / 208 |
| UOB (10 trees) | PAKDD | 1,568 | 63 | 2.39 | 56 / 200 / 441 |
| UOB (10 trees) | Electricity | 800 | 58 | 3.28 | 164 / 518 / 1,109 |
| UOB (10 trees) | ClickPrediction | 688 | 8,394 | 12.74 | 143,203 / 376,307 / 764,816 |
| UOB (10 trees) | AmazonEmployee | 416 | 1,002 | 79.80 | 189,869 / 478,288 / 958,985 |
| UOB (10 trees) | Spam | 16,208 | 293 | 2.01 | 18 / 73 / 164 |
| UOB (10 trees) | Twitter | 2,160 | 57 | 0.37 | 0 / 0 / 21 |

Check: the block formula equals the amount the code reserves for a woken leaf in 207 of 207 runs that logged it. Of the 585 ensemble runs with the reserved wake, 15 had a budget below the floor.

**River, floor.** In the sizing table of the paper, the floor of bagging in River is the fixed part as the method counts it at the end of the run (the schema, the trees without their nodes, the small objects of the ensemble and the memory of the method itself), plus one leaf object per tree. It is taken at the end because the schema is largest there. The count is never below the true size, so this floor is on the safe side. The leaf sizes of the two realisations are for leaves that hold all attributes (UOB in MOA; bagging and the single tree in River); a leaf of a random forest holds a subset.

**River.** Arrays of a compact leaf that has seen both classes (the paper's Eq. (5)) against the measured size, on the first 20,000 records of each stream with a single tree. "full leaves": learning leaves that have seen both classes and hold every attribute without a missing value.

| Stream | p | d | q | Formula (B) | Full leaves | Equal to the formula | Note |
|:--|:--|:--|:--|:--|:--|:--|:--|
| Covertype | 54 | 0 | 0 | 3,608 | 4 | 4 |  |
| KDDCup | 34 | 21 | 1 | 2,765 | 0 | – | lists come on top |
| Poker | 5 | 20 | 0 | 892 | 9 | 9 |  |
| Insects | 33 | 0 | 0 | 2,264 | 8 | 8 |  |
| Census | 13 | 133 | 7 | 3,325 | 0 | – | lists come on top |
| CreditCard | 30 | 0 | 0 | 2,072 | 0 | – | no learning leaf with statistics at the end of the prefix |
| GMSC | 10 | 0 | 0 | 792 | 0 | – | missing values: one more number per attribute |
| PAKDD | 14 | 27 | 0 | 1,587 | 8 | 8 |  |
| Electricity | 7 | 7 | 0 | 799 | 26 | 26 |  |
| ClickPrediction | 5 | 0 | 6 | 472 | 786 | 0 | lists come on top |
| AmazonEmployee | 0 | 0 | 9 | 152 | 516 | 0 | lists come on top |
| Spam | 0 | 998 | 0 | 17,198 | 4 | 4 |  |
| Twitter | 30 | 0 | 0 | 2,072 | 4 | 4 |  |

The leaf object with its class weights adds 296 B for two classes. On GMSC every leaf has missing values; with five numbers per numeric attribute the formula gives 936 B, equal to the measured size of all 9 leaves.

## S9. Practical equivalence: Bayesian signed-rank test (paper: Section 7.3, Table 8)

One value per stream (the median over the seeds), per learner and budget; our method with the reserved wake against stock and against each other limit. Each entry gives three probabilities: ours practically worse / practically equivalent / ours practically better. Region of practical equivalence: a difference below 0.01 in AUC and G-mean; for time, a ratio within 10% (ours slower / equivalent / ours faster). MOA: 12 streams (11 for the time of ARF); River: 13. The learning times of the single tree in MOA are too short to compare.

| Framework | Learner | Budget | Ours against | AUC | G-mean | Time |
|:--|:--|:--|:--|--:|--:|--:|
| MOA | ARF | 50% | stock | 0.00 / 1.00 / 0.00 | 0.15 / 0.85 / 0.00 | 0.01 / 0.10 / 0.89 |
| MOA | ARF | 50% | library limit | 0.00 / 1.00 / 0.00 | 0.14 / 0.84 / 0.02 | 0.00 / 0.01 / 0.99 |
| MOA | ARF | 50% | leaf cap | 0.00 / 0.99 / 0.01 | 0.00 / 1.00 / 0.00 | 0.00 / 0.01 / 0.99 |
| MOA | ARF | 50% | fewer trees | 0.03 / 0.97 / 0.00 | 0.15 / 0.85 / 0.00 | 0.47 / 0.14 / 0.39 |
| MOA | ARF | 25% | stock | 0.00 / 1.00 / 0.00 | 0.15 / 0.85 / 0.00 | 0.01 / 0.10 / 0.89 |
| MOA | ARF | 25% | library limit | 0.00 / 0.99 / 0.01 | 0.15 / 0.77 / 0.08 | 0.00 / 0.01 / 0.99 |
| MOA | ARF | 25% | leaf cap | 0.00 / 0.98 / 0.02 | 0.14 / 0.50 / 0.36 | 0.00 / 0.01 / 0.99 |
| MOA | ARF | 25% | fewer trees | 0.10 / 0.85 / 0.05 | 0.43 / 0.57 / 0.00 | 0.99 / 0.01 / 0.00 |
| MOA | ARF | 10% | stock | 0.02 / 0.98 / 0.00 | 0.35 / 0.57 / 0.08 | 0.00 / 0.03 / 0.97 |
| MOA | ARF | 10% | library limit | 0.00 / 0.99 / 0.01 | 0.27 / 0.56 / 0.17 | 0.00 / 0.01 / 0.99 |
| MOA | ARF | 10% | leaf cap | 0.00 / 0.93 / 0.07 | 0.14 / 0.08 / 0.78 | 0.00 / 0.01 / 0.99 |
| MOA | ARF | 10% | fewer trees | 0.07 / 0.63 / 0.30 | 0.72 / 0.28 / 0.00 | 0.99 / 0.01 / 0.00 |
| MOA | OOB | 50% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.09 / 0.36 / 0.55 |
| MOA | OOB | 50% | library limit | 0.00 / 1.00 / 0.00 | 0.00 / 0.84 / 0.16 | 0.00 / 0.00 / 1.00 |
| MOA | OOB | 50% | leaf cap | 0.00 / 1.00 / 0.00 | 0.00 / 0.96 / 0.04 | 0.00 / 0.00 / 1.00 |
| MOA | OOB | 50% | fewer trees | 0.00 / 0.98 / 0.02 | 0.00 / 1.00 / 0.00 | 0.82 / 0.02 / 0.16 |
| MOA | OOB | 25% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.09 / 0.36 / 0.55 |
| MOA | OOB | 25% | library limit | 0.00 / 0.75 / 0.25 | 0.00 / 0.38 / 0.62 | 0.00 / 0.02 / 0.98 |
| MOA | OOB | 25% | leaf cap | 0.00 / 0.94 / 0.06 | 0.00 / 0.48 / 0.52 | 0.00 / 0.00 / 1.00 |
| MOA | OOB | 25% | fewer trees | 0.00 / 0.12 / 0.88 | 0.00 / 0.37 / 0.63 | 0.85 / 0.00 / 0.15 |
| MOA | OOB | 10% | stock | 0.17 / 0.83 / 0.00 | 0.41 / 0.59 / 0.00 | 0.05 / 0.18 / 0.76 |
| MOA | OOB | 10% | library limit | 0.00 / 0.57 / 0.43 | 0.00 / 0.29 / 0.71 | 0.15 / 0.03 / 0.82 |
| MOA | OOB | 10% | leaf cap | 0.00 / 0.58 / 0.42 | 0.00 / 0.28 / 0.72 | 0.00 / 0.02 / 0.98 |
| MOA | OOB | 10% | fewer trees | 0.00 / 0.02 / 0.98 | 0.15 / 0.24 / 0.61 | 0.97 / 0.00 / 0.03 |
| MOA | UOB | 50% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.55 / 0.23 / 0.22 |
| MOA | UOB | 50% | library limit | 0.00 / 0.85 / 0.15 | 0.00 / 0.84 / 0.16 | 0.12 / 0.04 / 0.84 |
| MOA | UOB | 50% | leaf cap | 0.00 / 0.99 / 0.01 | 0.01 / 0.99 / 0.00 | 0.00 / 0.00 / 1.00 |
| MOA | UOB | 50% | fewer trees | 0.00 / 0.79 / 0.21 | 0.21 / 0.79 / 0.00 | 0.85 / 0.00 / 0.15 |
| MOA | UOB | 25% | stock | 0.15 / 0.85 / 0.00 | 0.15 / 0.85 / 0.00 | 0.44 / 0.25 / 0.30 |
| MOA | UOB | 25% | library limit | 0.02 / 0.79 / 0.18 | 0.12 / 0.47 / 0.40 | 0.14 / 0.12 / 0.74 |
| MOA | UOB | 25% | leaf cap | 0.00 / 0.91 / 0.09 | 0.00 / 0.57 / 0.43 | 0.00 / 0.00 / 1.00 |
| MOA | UOB | 25% | fewer trees | 0.15 / 0.11 / 0.75 | 0.39 / 0.44 / 0.17 | 0.91 / 0.04 / 0.05 |
| MOA | UOB | 10% | stock | 0.44 / 0.56 / 0.00 | 0.55 / 0.45 / 0.00 | 0.24 / 0.27 / 0.50 |
| MOA | UOB | 10% | library limit | 0.04 / 0.53 / 0.43 | 0.10 / 0.23 / 0.66 | 0.33 / 0.10 / 0.57 |
| MOA | UOB | 10% | leaf cap | 0.00 / 0.54 / 0.46 | 0.01 / 0.26 / 0.72 | 0.04 / 0.09 / 0.87 |
| MOA | UOB | 10% | fewer trees | 0.28 / 0.07 / 0.65 | 0.44 / 0.37 / 0.19 | 0.98 / 0.00 / 0.02 |
| MOA | Single tree | 50% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | – |
| MOA | Single tree | 50% | library limit | 0.00 / 0.85 / 0.15 | 0.01 / 0.70 / 0.28 | – |
| MOA | Single tree | 50% | leaf cap | 0.00 / 0.72 / 0.28 | 0.00 / 0.85 / 0.15 | – |
| MOA | Single tree | 25% | stock | 0.15 / 0.85 / 0.00 | 0.15 / 0.85 / 0.00 | – |
| MOA | Single tree | 25% | library limit | 0.15 / 0.51 / 0.34 | 0.15 / 0.39 / 0.46 | – |
| MOA | Single tree | 25% | leaf cap | 0.00 / 0.69 / 0.31 | 0.00 / 0.40 / 0.60 | – |
| MOA | Single tree | 10% | stock | 0.41 / 0.59 / 0.00 | 0.47 / 0.53 / 0.00 | – |
| MOA | Single tree | 10% | library limit | 0.11 / 0.50 / 0.39 | 0.15 / 0.25 / 0.60 | – |
| MOA | Single tree | 10% | leaf cap | 0.11 / 0.49 / 0.40 | 0.14 / 0.23 / 0.63 | – |
| River | ARF | 50% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.01 / 0.29 / 0.70 |
| River | ARF | 50% | library limit | 0.01 / 0.99 / 0.00 | 0.01 / 0.96 / 0.03 | 0.01 / 0.06 / 0.93 |
| River | ARF | 50% | leaf cap | 0.00 / 0.99 / 0.01 | 0.00 / 0.84 / 0.16 | 0.00 / 0.02 / 0.98 |
| River | ARF | 25% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.00 / 0.31 / 0.69 |
| River | ARF | 25% | library limit | 0.00 / 0.86 / 0.14 | 0.01 / 0.49 / 0.50 | 0.02 / 0.09 / 0.90 |
| River | ARF | 25% | leaf cap | 0.00 / 1.00 / 0.00 | 0.00 / 0.38 / 0.62 | 0.01 / 0.03 / 0.96 |
| River | ARF | 10% | stock | 0.27 / 0.73 / 0.00 | 0.32 / 0.68 / 0.00 | 0.04 / 0.29 / 0.67 |
| River | ARF | 10% | library limit | 0.01 / 0.74 / 0.25 | 0.00 / 0.26 / 0.74 | 0.17 / 0.17 / 0.66 |
| River | ARF | 10% | leaf cap | 0.00 / 0.96 / 0.04 | 0.01 / 0.31 / 0.67 | 0.05 / 0.15 / 0.81 |
| River | Bagging | 50% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.15 / 0.37 / 0.48 |
| River | Bagging | 50% | library limit | 0.00 / 1.00 / 0.00 | 0.00 / 0.99 / 0.01 | 0.11 / 0.07 / 0.82 |
| River | Bagging | 50% | leaf cap | 0.00 / 0.99 / 0.01 | 0.00 / 0.88 / 0.12 | 0.00 / 0.03 / 0.97 |
| River | Bagging | 25% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.17 / 0.35 / 0.48 |
| River | Bagging | 25% | library limit | 0.00 / 0.83 / 0.17 | 0.00 / 0.51 / 0.49 | 0.29 / 0.08 / 0.63 |
| River | Bagging | 25% | leaf cap | 0.00 / 0.84 / 0.16 | 0.00 / 0.54 / 0.46 | 0.11 / 0.11 / 0.78 |
| River | Bagging | 10% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.15 / 0.34 / 0.51 |
| River | Bagging | 10% | library limit | 0.00 / 0.41 / 0.59 | 0.00 / 0.35 / 0.65 | 0.57 / 0.03 / 0.39 |
| River | Bagging | 10% | leaf cap | 0.00 / 0.61 / 0.39 | 0.00 / 0.34 / 0.66 | 0.46 / 0.06 / 0.48 |
| River | Single tree | 50% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.36 / 0.34 / 0.30 |
| River | Single tree | 50% | library limit | 0.00 / 0.73 / 0.27 | 0.00 / 0.69 / 0.31 | 0.12 / 0.01 / 0.87 |
| River | Single tree | 50% | leaf cap | 0.00 / 0.71 / 0.29 | 0.00 / 0.72 / 0.28 | 0.16 / 0.03 / 0.81 |
| River | Single tree | 25% | stock | 0.00 / 1.00 / 0.00 | 0.00 / 1.00 / 0.00 | 0.58 / 0.24 / 0.17 |
| River | Single tree | 25% | library limit | 0.00 / 0.61 / 0.39 | 0.00 / 0.46 / 0.54 | 0.29 / 0.08 / 0.63 |
| River | Single tree | 25% | leaf cap | 0.00 / 0.61 / 0.39 | 0.00 / 0.47 / 0.53 | 0.32 / 0.09 / 0.60 |
| River | Single tree | 10% | stock | 0.14 / 0.86 / 0.00 | 0.27 / 0.73 / 0.00 | 0.54 / 0.14 / 0.33 |
| River | Single tree | 10% | library limit | 0.00 / 0.42 / 0.58 | 0.10 / 0.33 / 0.57 | 0.54 / 0.08 / 0.38 |
| River | Single tree | 10% | leaf cap | 0.00 / 0.42 / 0.58 | 0.06 / 0.26 / 0.68 | 0.53 / 0.04 / 0.43 |

With a wider region (0.02 for AUC and G-mean, 20% for time) the probabilities of equivalence are higher; they are not listed here.

## S10. Code and reproduction

| Item | Where |
|:--|:--|
| Method in MOA (Java) | `src/main/java/moa/classifiers/meta/bounded/` |
| Method in River (Python) | `river/bme/` (runner: `river/stock_river.py`; rivals: `river/rivals.py`; record-by-record comparison with stock: `river/identity.py`) |
| Run lists of the experiments (one line per run, with its budget) | `runs/` |

Software of the experiments: MOA 2020.07.1 on Java 21, with the size agent sizeofag 1.0.4; River 0.27.0 on Python 3.13.9 (numpy 2.5.5, scipy 1.18.1, psutil 7.2.2). The source also works with MOA 2024.07.0; the README describes what that release changes and what was tested on it. Seeds: 1009, 2027, 3061, 4079, 5099 for ensembles; 1009 for the single tree. All streams are public; their sources are given in Section 6 of the paper.
