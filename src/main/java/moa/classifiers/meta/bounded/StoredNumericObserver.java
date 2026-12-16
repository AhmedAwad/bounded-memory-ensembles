package moa.classifiers.meta.bounded;

import java.util.Set;
import java.util.TreeSet;
import com.github.javacliparser.IntOption;
import moa.classifiers.core.AttributeSplitSuggestion;
import moa.classifiers.core.attributeclassobservers.NumericAttributeClassObserver;
import moa.classifiers.core.conditionaltests.NumericAttributeBinaryTest;
import moa.classifiers.core.splitcriteria.SplitCriterion;
import moa.core.DoubleVector;
import moa.core.GaussianEstimator;
import moa.core.ObjectRepository;
import moa.core.Utils;
import moa.options.AbstractOptionHandler;
import moa.tasks.TaskMonitor;

/** MOA's GaussianNumericAttributeClassObserver, line for line, with its per-class numbers (weight, mean, variance sum, min, max) kept in the shared StatStore. */
public class StoredNumericObserver extends AbstractOptionHandler implements NumericAttributeClassObserver {
    private static final long serialVersionUID = 1L;
    public IntOption numBinsOption = new IntOption("numBins", 'n', "The number of bins.", 10, 1, Integer.MAX_VALUE);
    final int storeId, tree; long id = -1;
    int entries = 0; boolean dead = false, charged = false;   // entries this observer created in the store; dead once its leaf is gone
    void put(StatStore st, long k, double v) { if (this.dead) return; if (st.put(k, v) == 1) this.entries++; } int classSlots = 0;   // classSlots = MOA's attValDistPerClass.size()

    public StoredNumericObserver() { this(0, -1); }
    StoredNumericObserver(int storeId, int tree) { this.storeId = storeId; this.tree = tree; }

    StatStore s() { return StatStore.get(this.storeId); }
    long id() { if (this.id < 0) { this.id = StatStore.newObserverId(); s().observerBorn(this.tree, this.id); } return this.id; }

    static final class Est extends GaussianEstimator { private static final long serialVersionUID = 1L;
        Est set(double w, double m, double v) { this.weightSum = w; this.mean = m; this.varianceSum = v; return this; }
        double vs() { return this.varianceSum; } }
    static final Est SCRATCH = new Est();
    static final int W = 0, MEAN = 1, VAR = 2, MIN = 3, MAX = 4;
    long k(int field, int c) { return StatStore.key(id(), (field << 16) | c); }
    boolean has(int c) { return c < this.classSlots && !Double.isNaN(s().get(k(MIN, c))); }
    Est est(int c) { StatStore st = s(); return SCRATCH.set(st.get(k(W, c)), st.get(k(MEAN, c)), st.get(k(VAR, c))); }
    double min(int c) { return s().get(k(MIN, c)); }
    double max(int c) { return s().get(k(MAX, c)); }

    @Override
    public void observeAttributeClass(double attVal, int classVal, double weight) {
        if (Utils.isMissingValue(attVal)) return;
        StatStore st = s(); Est e;
        if (!has(classVal)) { e = SCRATCH.set(0, 0, 0); this.classSlots = Math.max(this.classSlots, classVal + 1); put(st, k(MIN, classVal), attVal); put(st, k(MAX, classVal), attVal); }
        else { e = est(classVal); if (attVal < min(classVal)) put(st, k(MIN, classVal), attVal); if (attVal > max(classVal)) put(st, k(MAX, classVal), attVal); }
        e.addObservation(attVal, weight);
        put(st, k(W, classVal), e.getTotalWeightObserved()); put(st, k(MEAN, classVal), e.getMean()); put(st, k(VAR, classVal), e.vs());
    }

    @Override
    public double probabilityOfAttributeValueGivenClass(double attVal, int classVal) { return has(classVal) ? est(classVal).probabilityDensity(attVal) : 0.0; }

    @Override
    public AttributeSplitSuggestion getBestEvaluatedSplitSuggestion(SplitCriterion criterion, double[] preSplitDist, int attIndex, boolean binaryOnly) {
        AttributeSplitSuggestion best = null;
        for (double splitValue : getSplitPointSuggestions()) {
            double[][] post = getClassDistsResultingFromBinarySplit(splitValue);
            double merit = criterion.getMeritOfSplit(preSplitDist, post);
            if (best == null || merit > best.merit) best = new AttributeSplitSuggestion(new NumericAttributeBinaryTest(attIndex, splitValue, true), post, merit);
        }
        return best;
    }

    public double[] getSplitPointSuggestions() {
        Set<Double> sv = new TreeSet<>(); double minValue = Double.POSITIVE_INFINITY, maxValue = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < this.classSlots; i++) if (has(i)) { if (min(i) < minValue) minValue = min(i); if (max(i) > maxValue) maxValue = max(i); }
        if (minValue < Double.POSITIVE_INFINITY) { double range = maxValue - minValue; int nb = this.numBinsOption.getValue();
            for (int i = 0; i < nb; i++) { double v = range / (nb + 1.0) * (i + 1) + minValue; if (v > minValue && v < maxValue) sv.add(v); } }
        double[] out = new double[sv.size()]; int i = 0; for (double v : sv) out[i++] = v; return out;
    }

    public double[][] getClassDistsResultingFromBinarySplit(double splitValue) {
        DoubleVector lhs = new DoubleVector(), rhs = new DoubleVector();
        for (int i = 0; i < this.classSlots; i++) if (has(i)) { Est e = est(i);
            if (splitValue < min(i)) rhs.addToValue(i, e.getTotalWeightObserved());
            else if (splitValue >= max(i)) lhs.addToValue(i, e.getTotalWeightObserved());
            else { double[] w = e.estimatedWeight_LessThan_EqualTo_GreaterThan_Value(splitValue); lhs.addToValue(i, w[0] + w[1]); rhs.addToValue(i, w[2]); } }
        return new double[][]{lhs.getArrayRef(), rhs.getArrayRef()};
    }

    /** Statistics are freed through the store (observerDied); nothing to do here. */
    @Override public void getDescription(StringBuilder sb, int indent) { }
    @Override protected void prepareForUseImpl(TaskMonitor monitor, ObjectRepository repository) { }
    @Override public void observeAttributeTarget(double attVal, double target) { throw new UnsupportedOperationException(); }
}
