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
        double[][] k = scratchCounts(); double[] t = totals(k);   // read the store once per call, not once per candidate
        for (int valIndex = 0; valIndex < maxVals; valIndex++) {
            double[][] post = binarySplit(k, t, valIndex); double merit = criterion.getMeritOfSplit(preSplitDist, post);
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

    public double[][] getClassDistsResultingFromBinarySplit(int valIndex) { double[][] k = scratchCounts(); return binarySplit(k, totals(k), valIndex); }

    /** Split scoring in O(C V) per attribute instead of MOA's O(C V^2): the counts are read once into a scratch array
     *  (dropped on return, never part of the model), and "v vs rest" is total - count(v). MOA re-sums all other values
     *  for every candidate v. The weights are whole numbers (Poisson draws, instance weight 1), so both sums are exact
     *  and equal: same candidates, merits, splits and votes. The DoubleVector calls mirror MOA's (same array lengths). */
    double[][] scratchCounts() {
        double[][] k = new double[classSlots()][];
        for (int c = 0; c < k.length; c++) if (this.present[c]) { k[c] = new double[this.numValues[c]]; for (int j = 0; j < k[c].length; j++) k[c][j] = count(j, c); }
        return k;
    }

    static double[] totals(double[][] k) { double[] t = new double[k.length]; for (int c = 0; c < k.length; c++) if (k[c] != null) for (double v : k[c]) t[c] += v; return t; }

    static double[][] binarySplit(double[][] k, double[] t, int valIndex) {
        DoubleVector eq = new DoubleVector(), ne = new DoubleVector();
        for (int c = 0; c < k.length; c++) if (k[c] != null) { int n = k[c].length; boolean in = valIndex < n;
            if (in) eq.addToValue(c, k[c][valIndex]);
            if (n - (in ? 1 : 0) > 0) ne.addToValue(c, in ? t[c] - k[c][valIndex] : t[c]); }
        return new double[][]{eq.getArrayRef(), ne.getArrayRef()};
    }

    @Override public void getDescription(StringBuilder sb, int indent) { }
    @Override protected void prepareForUseImpl(TaskMonitor monitor, ObjectRepository repository) { }
    @Override public void observeAttributeTarget(double attVal, double target) { throw new UnsupportedOperationException(); }
}
