package moa.classifiers.meta.bounded;

/** Fixed levels (90% / 95%), but when waking the fixed part of the model is counted at the highest size it has had:
 *  leaves are not woken into room that the fixed part (tree frames, detectors) has needed before. */
public final class PeakFixedPartLevels implements Levels {
    @Override public double low() { return 0.90; }
    @Override public double high() { return 0.95; }
    @Override public double keptFree(ForestView f) { return Math.max(0, f.highestFixedPart() - f.fixedPart()); }
}
