package moa.classifiers.meta.bounded;

/** What a policy may know about the whole model. Read-only. */
public interface ForestView {
    long budget();
    long committed();
    /** Bytes of a learning leaf without statistics, beyond what it takes while frozen. */
    double emptyLeaf();
    /** The same with statistics of the given size. */
    double leafWith(double statisticsBytes);
    /** The same when no leaf is learning from which to estimate. */
    double firstLeaf();
    /** Bytes of the complete statistics block of a leaf: every class, every cell. Known from the stream header. */
    long fullBlock();
    /** Bytes of the model outside its trees' nodes (tree frames, detectors), now and at their highest so far. */
    long fixedPart();
    long highestFixedPart();
    /** The highest usefulness among the leaves frozen since the last round of waking; negative if none was frozen. */
    double highestFrozenSinceLastWake();
}
