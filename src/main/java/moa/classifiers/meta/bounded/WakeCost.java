package moa.classifiers.meta.bounded;

/** Slot 1: how much memory is a leaf that is about to be woken counted for? */
public interface WakeCost {
    /** A round of waking starts: every learning leaf is shown once. */
    void begin();
    void observe(LeafView learningLeaf);
    /** Bytes charged to the budget for each woken leaf, held until its first split check. Must not change during the life of a model. */
    long reserved(ForestView f);
    /** How many leaves may be woken into this many free bytes. */
    double fitting(ForestView f, double freeBytes);
    /** Bytes that must be free to wake one more leaf. */
    double needed(ForestView f);
    /** Bytes kept aside for each woken leaf during this round without being charged. */
    double heldBack(ForestView f);
}
