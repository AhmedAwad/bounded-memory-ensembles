# A memory budget for the whole model of streaming Hoeffding-tree ensembles

Research code for a memory budget, in bytes, on the WHOLE model of streaming Hoeffding-tree ensembles. The budget is
checked before the model grows, and the learner itself is unchanged: while the budget does not bind, the predictions
are identical to those of the stock learner. The design is realised twice: in
[MOA](https://moa.cms.waikato.ac.nz/) (Java) and in [River](https://riverml.xyz/) (Python).

Extra tables that do not fit in the paper are in [`SUPPLEMENT.md`](SUPPLEMENT.md) (items S1 to S9).

## 1. Method

- **Compact leaf block.** The statistics of a leaf are kept in one array per class:
  `[class weight | mean, variance sum, min, max per numeric attribute | one count per declared value of a nominal attribute]`.
  The numbers and the operations on them are those of the stock learner. What can be deduced is not stored (the class
  weight once per row; a weight per attribute only after a missing value). Nominal attributes with many values keep
  sorted lists of the values seen. The size of a block is a known function of the classes, attributes and values.
- **One count, asked before growth.** One number holds the bytes committed by the whole model. A new block, the
  growth of a block, a split with its new leaves, a branch for an unseen value and the waking of a leaf are taken
  only if they fit.
- **The part outside the leaves** (trees, ensemble object, drift detectors, stream description) is counted from the
  state of the ensemble after every record and measured in full only as an audit (every 1,000 records).
- **Freezing and waking.** When a step does not fit, the least useful leaves of ALL trees stop learning (they keep
  predicting) until the count falls to 90% of the budget; when memory is free, the most useful frozen leaves resume,
  up to 95%. Four wake rules are provided:

  | Rule (paper) | MOA policies | River policies |
  |---|---|---|
  | Eager | `EmptyWakeCost` | `EmptyWakeCost` |
  | Reserved (default) | none (`FullBlockWakeCost`, `AdmitAll`) | none |
  | Selective | `EmptyWakeCost,AdmitAboveLastFrozen` | `EmptyWakeCost,AdmitAboveLastFrozen` |
  | Reserved and selective | `AdmitAboveLastFrozen` | `AdmitAboveLastFrozen` |

- **Floor.** No budget below the fixed part of the model (with one leaf per tree) can be kept. The method reports at
  the start of a run whether the budget is below this floor.

## 2. Repository layout

| Path | Content |
|---|---|
| `src/main/java/moa/classifiers/meta/bounded/` | MOA realisation: `BoundedEnsemble` (a MOA classifier), `LeafBlock` (the block), `StatStore` (the count, freezing, waking, audit), `StoredHoeffdingTree`, `StoredARFTree`, the policy classes, `CountVerifier` |
| `src/main/java/moa/classifiers/meta/imbalanced/onlinebagging/` | `OOB`, `UOB` (online over- and under-bagging) |
| `src/main/java/moa/tasks/` | `RunnerBoundedMemory` (experiment runner), `LeafCap` (the leaf-cap rival) |
| `river/bme/` | River realisation: `block.py` (leaves and learners), `budget.py` (the count, policies, audit), `verify.py` |
| `river/` | `stock_river.py` (experiment runner, also for stock River and the two rivals), `rivals.py` (leaf cap), `identity.py` (record-by-record comparison with stock River) |
| `runs/` | run lists of the paper's experiments: one line per run, with the exact budget, for both libraries ([`runs/README.md`](runs/README.md)) |
| `SUPPLEMENT.md` | supplementary tables of the paper |

Run outputs and logs are large and are not versioned.

## 3. MOA realisation

**Releases.** The experiments of the paper use MOA 2020.07.1 on Java 21, the release of our earlier work with these
learners. After the experiments, we examined the latest release, MOA 2024.07.0:

- The single Hoeffding tree, OOB and UOB are unchanged there; stock and our method give the same results on both releases.
- The adaptive random forest is not: a leaf draws its attributes differently and uses all of them (the earlier release
  leaves the last one out), and the drift detector clears its flag at every input. Stock ARF therefore gives slightly
  different results on 2024.07.0 (for example, on Electricity: AUC .9558 against .9600).
- The source in this repository works with both releases; the release is recognised at start-up. On 2024.07.0, in
  preliminary tests (one seed, some streams as prefixes), the votes of our ARF without a budget are identical to
  stock's on seven streams, and the budget was kept on six.
- The ARF numbers of the paper are those of MOA 2020.07.1. `pom.xml` builds against that release.

Build (Java 11 or later, Maven 3):

```bash
mvn clean package        # -> target/bounded-memory-ensembles-1.0.0.jar (shaded, includes MOA 2020.07.1)
```

Sizes are measured with MOA's Java agent `sizeofag-1.0.4.jar` (Maven Central: `com.github.fracpete:sizeofag:1.0.4`).
On Java 17 or later add `--add-opens java.base/java.{util,lang,util.concurrent,io,math,text}=ALL-UNNAMED`.

`BoundedEnsemble` is an ordinary MOA classifier (options: `-l` learner to bound, `-b` budget in kB = 1,000 bytes,
`-r` random seed given to the learner, `-p` policies):

```bash
java -javaagent:sizeofag-1.0.4.jar -cp target/bounded-memory-ensembles-1.0.0.jar moa.DoTask \
  "EvaluatePrequential -l (meta.bounded.BoundedEnsemble -l meta.AdaptiveRandomForest -b 50000) \
   -s (ArffFileStream -f elec.arff) -f 5000"
```

Experiment runner, one configuration per JVM, test-then-train on a binary ARFF stream:

```bash
java -Xmx6g -javaagent:sizeofag-1.0.4.jar -cp target/bounded-memory-ensembles-1.0.0.jar moa.tasks.RunnerBoundedMemory \
  --data elec.arff --name E_ARF_test --method ARF --rule Bound5000 --trees 100 --seed 1009 --every 250 --out E.csv
```

Methods: `ARF`, `OOB`, `UOB`, `HT`. Rules: `MOA` (stock), `Bound<kB>` (ours), `Stored<MB>` (our storage without a
budget), `MoaLim<kB>` (MOA's own per-tree limit), `Cap<kB>` (leaf cap), `Fewer<kB>` (fewer trees via `--trees`).
A wake rule other than the default is chosen with `-Dbme.policies=<names>` (table in Section 1). Output: a CSV per
size check and `RESULT`, `BOUNDAUDIT`, `STORE`, `CAUSES` lines on standard output.

## 4. River realisation

Python 3.13.9 with the packages of [`river/requirements.txt`](river/requirements.txt): River 0.27.0, numpy 2.5.5,
scipy 1.18.1, psutil 7.2.2. These are the releases of the paper's experiments.

```bash
python river/stock_river.py --data elec.arff --name E_ARF_test --method ARF --trees 10 --seed 1009 \
  --block 1 --budget 3383708 --every 1132 --out E.csv
```

Methods: `ARF`, `BAG` (online bagging of Hoeffding trees), `HT`. Without `--block` the stock River learner runs
(`--python_tree 1` makes River use its Python tree, which is the reference of the experiments). `--block 1` uses our
leaves; `--budget BYTES` adds the budget; `--policies <names>` chooses a wake rule; `--rival RiverLimit` or
`--rival LeafCap` runs one of the two other limits on stock River. The header of the ARFF file is offered as a
schema; `--declare 0 --order 0` withholds it.

`python river/identity.py --data elec.arff --method ARF --trees 10` compares our learner with stock River record by
record.

## 5. Experiments of the paper

- **Streams:** 13 real streams with binary labels (sources in the paper).
- **MOA:** ARF (100 trees), OOB and UOB (10 trees), single Hoeffding tree, default settings; Java 21.
- **River:** ARF (10 trees), online bagging (10 trees), single Hoeffding tree, default settings, Python tree.
- **Seeds:** 1009, 2027, 3061, 4079, 5099 for ensembles; 1009 for the single tree.
- **Budgets:** 50%, 25% and 10% of the stock learner's peak size on the stream.

Every run of the paper is one line of the lists in [`runs/`](runs/), with its exact budget; [`runs/README.md`](runs/README.md)
gives the command that a line stands for.

## License

GPL-3.0 (as MOA). See [`LICENSE`](LICENSE).
