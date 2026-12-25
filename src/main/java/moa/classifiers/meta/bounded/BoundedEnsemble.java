package moa.classifiers.meta.bounded;

import com.github.javacliparser.IntOption;
import com.yahoo.labs.samoa.instances.Instance;
import moa.classifiers.AbstractClassifier;
import moa.classifiers.Classifier;
import moa.classifiers.MultiClassClassifier;
import moa.classifiers.meta.AdaptiveRandomForest;
import moa.classifiers.meta.OzaBag;
import moa.classifiers.trees.HoeffdingTree;
import moa.core.Measurement;
import moa.options.ClassOption;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hard memory bound for a whole Hoeffding-tree ensemble, with the learner unchanged.
 *
 * Wraps a stock MOA learner (AdaptiveRandomForest, OzaBag or a subclass such as OOB/UOB, or a single HoeffdingTree)
 * and swaps its trees for StoredARFTree / StoredHoeffdingTree: the same trees, whose attribute observers keep their
 * statistics in one exact store shared by all trees (StatStore). One forest-wide ledger is checked before every
 * commitment (split, new statistics entry, new or background tree); if it does not fit, the least promising active
 * leaves of the whole forest are frozen, then woken again when memory is released, else the commitment is postponed.
 * While the budget is not binding, predictions are identical to the stock learner.
 *
 * Use it like any MOA classifier, e.g.
 *   EvaluatePrequential -l (meta.bounded.BoundedEnsemble -l meta.AdaptiveRandomForest -b 50000) -s (ArffFileStream -f x.arff)
 * The true model size is the size of getInner() plus store().bytes().
 */
public class BoundedEnsemble extends AbstractClassifier implements MultiClassClassifier {
    private static final long serialVersionUID = 1L;
    static final AtomicInteger NEXT_ID = new AtomicInteger(1000);   // ids below 1000 are free for direct use of StatStore

    public ClassOption learnerOption = new ClassOption("learner", 'l',
        "Stock learner to bound: AdaptiveRandomForest, OzaBag or a subclass (e.g. OOB, UOB), or HoeffdingTree.", Classifier.class, "meta.AdaptiveRandomForest");
    public IntOption budgetOption = new IntOption("budgetKB", 'b',
        "Memory budget for the whole model, in kB (1 kB = 1,000 bytes).", 10000, 1, Integer.MAX_VALUE);
    public IntOption seedOption = new IntOption("randomSeed", 'r',
        "Random seed given to the learner (setRandomSeed, and the learner's own randomSeed option if it has one).", 1);

    public com.github.javacliparser.StringOption policiesOption = new com.github.javacliparser.StringOption("policies", 'p',
        "Policies to use, as class names separated by commas (e.g. FullBlockWakeCost,AdmitAll); slots not named keep the standard policy.", "");

    protected Classifier inner;
    protected StatStore store;
    protected boolean given = false, prepared = false;

    public BoundedEnsemble() { }

    /** A learner configured in code (not yet prepared), bounded by an existing store. */
    public BoundedEnsemble(Classifier inner, StatStore store) { this.inner = inner; this.store = store; this.given = true; }

    public Classifier getInner() { return this.inner; }
    public StatStore store() { return this.store; }

    /** Replaces the trees of a stock learner by the stored trees linked to store id {@code id}. Options are kept. */
    public static void useStoredTrees(Classifier c, int id) {
        if (c instanceof AdaptiveRandomForest) {
            AdaptiveRandomForest r = (AdaptiveRandomForest) c;
            String def = r.treeLearnerOption.getValueAsCLIString(); int sp = def.indexOf(' ');
            r.treeLearnerOption.setValueViaCLIString(StoredARFTree.class.getName() + " -Z " + id + (sp < 0 ? "" : def.substring(sp)));
        } else if (c instanceof OzaBag) {
            OzaBag o = (OzaBag) c;
            String def = o.baseLearnerOption.getValueAsCLIString(); int sp = def.indexOf(' ');
            String cls = sp < 0 ? def : def.substring(0, sp);
            if (!cls.equals("trees.HoeffdingTree") && !cls.equals(HoeffdingTree.class.getName()))
                throw new IllegalArgumentException("base learner must be a HoeffdingTree, got " + cls);
            o.baseLearnerOption.setValueViaCLIString(StoredHoeffdingTree.class.getName() + " -Z " + id + (sp < 0 ? "" : def.substring(sp)));
        } else throw new IllegalArgumentException("supported: AdaptiveRandomForest, OzaBag (and subclasses such as OOB/UOB), HoeffdingTree; got " + c.getClass().getName());
    }

    /** Seeds a learner as the experiment runner does: setRandomSeed, plus its own public randomSeedOption (e.g. OOB/UOB). */
    public static void seed(Classifier c, int seed) {
        c.setRandomSeed(seed);
        try { Object o = c.getClass().getField("randomSeedOption").get(c); if (o instanceof IntOption) ((IntOption) o).setValue(seed); } catch (Exception e) { }
    }

    @Override
    public void resetLearningImpl() {
        if (!this.given || this.store == null) {
            this.store = new StatStore(this.budgetOption.getValue() * 1000L, true, Policies.named(this.policiesOption.getValue().isEmpty() ? System.getProperty("bme.policies") : this.policiesOption.getValue()));
            // a fresh, unprepared learner from the option's CLI string, so the stored trees are in place before it builds its trees
            Classifier c;
            try { c = (Classifier) ClassOption.cliStringToObject(this.learnerOption.getValueAsCLIString(), Classifier.class, null); }
            catch (Exception e) { throw new IllegalArgumentException("cannot build learner " + this.learnerOption.getValueAsCLIString(), e); }
            if (c.getClass() == HoeffdingTree.class) {   // a single tree: same options, stored observers
                StoredHoeffdingTree t = new StoredHoeffdingTree();
                String cli = c.getOptions().getAsCLIString();   // only options that differ from the defaults
                if (!cli.trim().isEmpty()) t.getOptions().setViaCLIString(cli);
                c = t;
            }
            this.inner = c;
            seed(this.inner, this.seedOption.getValue());
        }
        int id = NEXT_ID.getAndIncrement();
        StatStore.register(id, this.store);
        if (this.inner instanceof StoredHoeffdingTree) ((StoredHoeffdingTree) this.inner).storeIdOption.setValue(id);
        else useStoredTrees(this.inner, id);
        this.store.attach(this.inner);
        if (getModelContext() != null) this.inner.setModelContext(getModelContext());
        this.inner.prepareForUse();
        this.given = false;   // a later reset builds a fresh learner from the options
        this.prepared = true;
    }

    @Override
    public void setModelContext(com.yahoo.labs.samoa.instances.InstancesHeader ih) {   // MOA tasks set the context after preparing
        super.setModelContext(ih);
        if (this.prepared && !trainingHasStarted()) resetLearning();   // context came after preparing: rebuild with it, as when it comes first
        else if (this.inner != null) this.inner.setModelContext(ih);
    }

    @Override
    public void trainOnInstanceImpl(Instance inst) {
        this.store.tick();   // once per instance, before the learner trains
        this.inner.trainOnInstance(inst);
        this.store.afterRecord();   // the learner's own state may have grown during this record
    }

    @Override
    public double[] getVotesForInstance(Instance inst) { return this.inner.getVotesForInstance(inst); }

    @Override
    public boolean isRandomizable() { return true; }

    @Override
    protected Measurement[] getModelMeasurementsImpl() {
        return new Measurement[] {
            new Measurement("budget (bytes)", this.store == null ? 0 : this.store.budget),
            new Measurement("committed (bytes)", this.store == null ? 0 : this.store.committed()),
            new Measurement("store (bytes)", this.store == null ? 0 : this.store.bytes()) };
    }

    @Override
    public void getModelDescription(StringBuilder out, int indent) { out.append("BoundedEnsemble over ").append(this.inner == null ? "?" : this.inner.getClass().getName()); }
}
