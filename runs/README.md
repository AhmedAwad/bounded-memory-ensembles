# Run lists of the paper's experiments

One run per line. The stream name is the name of its ARFF file without the extension.

## MOA

`moa_ours.list` and `moa_stock_and_other_limits.list`, line format:

```
<name> <stream> <records> <learner> <rule> <trees> <seed>
```

Each line is one call of the experiment runner (README, Section 3):

```bash
java -Xmx6g -javaagent:sizeofag-1.0.4.jar -cp target/bounded-memory-ensembles-1.0.0.jar moa.tasks.RunnerBoundedMemory \
  --data <stream>.arff --name <name> --limit <records> --method <learner> --rule <rule> --trees <trees> --seed <seed> \
  --every <E> --out <name>.csv
```

with `E` = the larger of 250 and `records` / 200 (the size of the model is measured every `E` records).

| Rule | Method |
|---|---|
| `MOA` | the stock learner |
| `Stored<MB>` | our storage without a budget |
| `Bound<kB>` | our method with a budget of this many kB (1 kB = 1,000 bytes) |
| `MoaLim<kB>` | the library's own limit |
| `Cap<kB>` | leaf cap |
| `Fewer<kB>` | fewer trees (the number of trees is in the line) |

The lines with `Bound` were run once per wake rule. The rule is chosen with a Java property before `-cp`:

| Wake rule | Property |
|---|---|
| Reserved (default) | none |
| Eager | `-Dbme.policies=EmptyWakeCost` |
| Selective | `-Dbme.policies=EmptyWakeCost,AdmitAboveLastFrozen` |
| Reserved and selective | `-Dbme.policies=AdmitAboveLastFrozen` |

## River

`river_stock.list`, `river_ours.list` and `river_other_limits.list`, line format:

```
<name> <stream> <learner> <trees> <seed> <arguments>
```

Each line is one call of the runner (README, Section 4):

```bash
python river/stock_river.py --data <stream>.arff --name <name> --method <learner> --trees <trees> --seed <seed> \
  --out <name>.csv <arguments>
```

The budgets are in bytes: 50%, 25% and 10% of the peak size of the stock run of the same stream, learner and seed.
In `river_ours.list`, the name tells the wake rule: `none` = our storage without a budget, `idea1` = reserved
(default), `base` = eager, `idea2` = selective, `both` = reserved and selective.
