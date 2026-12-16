package moa.classifiers.meta.bounded;

import moa.classifiers.core.AttributeSplitSuggestion;
import moa.classifiers.core.attributeclassobservers.DiscreteAttributeClassObserver;
import moa.classifiers.core.conditionaltests.NominalAttributeBinaryTest;
import moa.classifiers.core.conditionaltests.NominalAttributeMultiwayTest;
import moa.classifiers.core.splitcriteria.SplitCriterion;
import moa.core.DoubleVector;
import moa.core.ObjectRepository;
import moa.core.Utils;
import moa.options.AbstractOptionHandler;
import moa.tasks.TaskMonitor;

/**
 * MOA's NominalAttributeClassObserver, line for line, with its per-class value counts kept in the shared StatStore.
 * Per class the observer keeps only MOA's vector length (numValues) and the sum of the vector; the sum is kept running
 * (MOA re-adds the vector), equal to MOA's whenever weights are integers.
 */
public class StoredNominalObserver extends AbstractOptionHandler implements DiscreteAttributeClassObserver {
    private static final long serialVersionUID = 1L;
    final int storeId, tree; long id = -1;
    int entries = 0; boolean dead = false, charged = false;   // entries this observer created in the store; dead once its leaf is gone
    void put(StatStore st, long k, double v) { if (this.dead) return; if (st.put(k, v) == 1) this.entries++; }
    protected double totalWeightObserved = 0.0, missingWeightObserved = 0.0;
    int[] numValues = new int[0]; double[] sum = new double[0]; boolean[] present = new boolean[0];   // per class, MOA's attValDistPerClass

    public StoredNominalObserver() { this(0, -1); }
    StoredNominalObserver(int storeId, int tree) { this.storeId = storeId; this.tree = tree; }

    StatStore s() { return StatStore.get(this.storeId); }
    long id() { if (this.id < 0) { this.id = StatStore.newObserverId(); s().observerBorn(this.tree, this.id); } return this.id; }
    long k(int value, int c) { return StatStore.key(id(), (value << 4) | c); }
    double count(int value, int c) { if (value >= this.numValues[c]) return 0; double v = s().get(k(value, c)); return Double.isNaN(v) ? 0 : v; }
    int classSlots() { return this.present.length; }

    @Override
    public void observeAttributeClass(double attVal, int classVal, double weight) {
        if (Utils.isMissingValue(attVal)) this.missingWeightObserved += weight;
        else { int v = (int) attVal;
            if (classVal >= this.present.length) { int n = classVal + 1; this.present = java.util.Arrays.copyOf(this.present, n); this.numValues = java.util.Arrays.copyOf(this.numValues, n); this.sum = java.util.Arrays.copyOf(this.sum, n); }
            this.present[classVal] = true; if (v + 1 > this.numValues[classVal]) this.numValues[classVal] = v + 1;
            put(s(), k(v, classVal), count(v, classVal) + weight); this.sum[classVal] += weight; }
        this.totalWeightObserved += weight;
    }

    @Override
    public double probabilityOfAttributeValueGivenClass(double attVal, int classVal) {
        return classVal < this.present.length && this.present[classVal] ? (count((int) attVal, classVal) + 1.0) / (this.sum[classVal] + this.numValues[classVal]) : 0.0;
    }

    public double totalWeightOfClassObservations() { return this.totalWeightObserved; }
    public double weightOfObservedMissingValues() { return this.missingWeightObserved; }

    @Override
    public AttributeSplitSuggestion getBestEvaluatedSplitSuggestion(SplitCriterion criterion, double[] preSplitDist, int attIndex, boolean binaryOnly) {
        AttributeSplitSuggestion best = null; int maxVals = getMaxAttValsObserved();
        if (!binaryOnly) { double[][] post = getClassDistsResultingFromMultiwaySplit(maxVals);
            best = new AttributeSplitSuggestion(new NominalAttributeMultiwayTest(attIndex), post, criterion.getMeritOfSplit(preSplitDist, post)); }
        for (int valIndex = 0; valIndex < maxVals; valIndex++) {
            double[][] post = getClassDistsResultingFromBinarySplit(valIndex); double merit = criterion.getMeritOfSplit(preSplitDist, post);
            if (best == null || merit > best.merit) best = new AttributeSplitSuggestion(new NominalAttributeBinaryTest(attIndex, valIndex), post, merit);
        }
        return best;
    }

    public int getMaxAttValsObserved() { int m = 0; for (int c = 0; c < classSlots(); c++) if (this.present[c] && this.numValues[c] > m) m = this.numValues[c]; return m; }

    public double[][] getClassDistsResultingFromMultiwaySplit(int maxVals) {
        DoubleVector[] r = new DoubleVector[maxVals]; for (int i = 0; i < maxVals; i++) r[i] = new DoubleVector();
        for (int c = 0; c < classSlots(); c++) if (this.present[c]) for (int j = 0; j < this.numValues[c]; j++) r[j].addToValue(c, count(j, c));
        double[][] d = new double[maxVals][]; for (int i = 0; i < maxVals; i++) d[i] = r[i].getArrayRef(); return d;
    }

    public double[][] getClassDistsResultingFromBinarySplit(int valIndex) {
        DoubleVector eq = new DoubleVector(), ne = new DoubleVector();
        for (int c = 0; c < classSlots(); c++) if (this.present[c]) for (int j = 0; j < this.numValues[c]; j++) { if (j == valIndex) eq.addToValue(c, count(j, c)); else ne.addToValue(c, count(j, c)); }
        return new double[][]{eq.getArrayRef(), ne.getArrayRef()};
    }

    @Override public void getDescription(StringBuilder sb, int indent) { }
    @Override protected void prepareForUseImpl(TaskMonitor monitor, ObjectRepository repository) { }
    @Override public void observeAttributeTarget(double attVal, double target) { throw new UnsupportedOperationException(); }
}
