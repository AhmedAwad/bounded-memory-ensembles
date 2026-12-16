# Bounded-memory Hoeffding-tree ensembles

Research code for a hard memory bound on the WHOLE model of streaming Hoeffding-tree ensembles in
[MOA](https://moa.cms.waikato.ac.nz/), with the learner unchanged. The bounded learner predicts exactly as the
stock MOA learner while the budget is not binding; when it binds, only growth is controlled.

## 1. Method

`moa.classifiers.meta.bounded.BoundedEnsemble` wraps a stock MOA learner (AdaptiveRandomForest, OzaBag or a
subclass such as OOB/UOB, or a single HoeffdingTree) and replaces its trees by the same trees with stored observers:

- **Shared exact store** (`StatStore`): the statistics of MOA's own attribute observers (Gaussian per class for
  numeric attributes, counts for nominal ones; `StoredNumericObserver`, `StoredNominalObserver` follow MOA line for
  line) for all trees, in one open-addressing table keyed by (leaf, attribute, value or slot, class). Entries of
  split, frozen or dropped leaves and trees are deleted.
- **One forest-wide ledger, checked before each commitment**: a split (MOA's `attemptToSplit` with one inserted
  gate), a new statistics entry, observer or leaf, a table growth, a new or background tree. Unit sizes are measured
  once with MOA's `SizeOf`; the part outside the trees (ensemble, drift detectors) is measured every 1,000 instances,
  and ARF's ADWIN bucket rows are charged as they appear.
- **When a commitment does not fit**: freeze the least promising active leaves of the whole forest (MOA's promise
  and deactivation), only those less promising than the requester, down to 90% of the budget; wake the most
  promising frozen leaves while usage is at most 90%, up to 95%; otherwise postpone the commitment.
- **Floor**: a budget below the model's fixed part (header, ensemble objects, detectors, minimum table) cannot be
  met; the size at the first check shows it.

## 2. Repository layout

| Path | Content |
|---|---|
| `src/main/java/moa/classifiers/meta/bounded/` | the method: `BoundedEnsemble` (MOA classifier), `StatStore`, `StoredHoeffdingTree`, `StoredARFTree`, `StoredNumericObserver`, `StoredNominalObserver`, `BoundedTree`, `FrozenLeaf`, `LedgerProbe` (diagnostic line) |
| `src/main/java/moa/classifiers/meta/imbalanced/onlinebagging/` | `OOB`, `UOB` (Online Over-/Under-Bagging), the same source as in the oversampling study's repository |
| `src/main/java/moa/tasks/` | `RunnerBoundedMemory` (experiment runner), `LeafCap` (leaf-cap rival) |
| `scripts/analysis/` | Python analysis of the runs (tables, tests, figures); run from the repository root |
| `vm/` | run lists (`vm/grid/`, `vm/up_fix/`) and the scripts that ran them on two cloud VMs |
| `checks/`, `smoke_abl/`, `archive/`, `legacy/`, `figures/` | local only, not versioned: run outputs, laptop checks, old snapshots and builds, the exact source of the run builds, figure drafts |

## 3. Build

Java 11 or later, Maven 3:

```bash
mvn clean package        # -> target/bounded-memory-ensembles-1.0.0.jar (shaded, includes MOA 2020.07.1)
```

`SizeOf` needs MOA's Java agent `sizeofag-1.0.4.jar` (Maven Central: `com.github.fracpete:sizeofag:1.0.4`). On Java
17+ add `--add-opens java.base/java.{util,lang,util.concurrent,io,math,text}=ALL-UNNAMED`.

## 4. Use in MOA

`BoundedEnsemble` is an ordinary MOA classifier (options: `-l` learner to bound, `-b` budget in kB = 1,000 bytes,
`-r` random seed given to the learner):

```bash
java -javaagent:sizeofag-1.0.4.jar -cp target/bounded-memory-ensembles-1.0.0.jar moa.DoTask \
  "EvaluatePrequential -l (meta.bounded.BoundedEnsemble -l meta.AdaptiveRandomForest -b 50000) \
   -s (ArffFileStream -f elec.arff) -f 5000"
```

`-l (meta.imbalanced.onlinebagging.OOB -s 10)` bounds OOB; `-l trees.HoeffdingTree` a single tree. The learner's
own options are kept; only its trees are replaced. Inside `EvaluatePrequential` it gives exactly the predictions of
the experiment runner (checked on four learners). The true model size is `SizeOf(getInner()) + store().bytes()`.

## 5. Experiment runner

One configuration per JVM, test-then-train on a binary ARFF stream, memory audited every `--every` instances:

```bash
java -Xmx6g -javaagent:sizeofag-1.0.4.jar -cp target/bounded-memory-ensembles-1.0.0.jar moa.tasks.RunnerBoundedMemory \
  --data elec.arff --name E_ARF_Bound_test --method ARF --rule Bound5000 --trees 100 --seed 1009 --every 250 --out E.csv
```

Rules: `MOA` (stock), `Bound<kB>` (ours), `Stored<MB>` (stored trees, no bound: identity check), `MoaLim<kB>` (MOA's
own per-tree limit), `Cap<kB>` (leaf cap), `Fewer<kB>` (fewer trees via `--trees`, audited); FewBound = `Bound<kB>`
with fewer trees. Output: a CSV per check and `RESULT`, `BOUNDAUDIT`, `STORE`, `CAUSES` lines on stdout. System
properties: `bme.freeze=forest|tree|none` (ablations), `bme.noDetectorCharge`, `bme.gapdiag`.

Protocol of the study: ARF (100 trees), OOB and UOB (10 members) at MOA defaults; 12 real
binary streams (the real streams of the oversampling study); seeds 1009, 2027, 3061, 4079, 5099; budgets 50/25/10%
of the stock learner's peak memory; the run lists in `vm/grid/` give every configuration.

## 6. Status

Runs on the cloud VMs are being completed (ARF with the final build). Results and tables will be added when they are
final.

## License

GPL-3.0 (as MOA). See [`LICENSE`](LICENSE).
