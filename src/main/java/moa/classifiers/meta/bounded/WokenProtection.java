package moa.classifiers.meta.bounded;

/** Slot 4: is this learning leaf protected? Protected leaves are frozen only after all others; the base still freezes them if the budget needs it. */
public interface WokenProtection {
    boolean protectedNow(LeafView learningLeaf);
    /** Firm: a protected leaf is not frozen for growth that can wait (a split, a leaf for a new branch); that growth is postponed.
     *  It is still frozen, after all others, when the model must fit: a new tree, statistics already being stored, parts outside the trees. */
    default boolean firm() { return false; }
}
