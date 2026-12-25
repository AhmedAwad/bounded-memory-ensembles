package moa.classifiers.meta.bounded;

/** Slot 3: which leaves are frozen first? The lowest rank goes first. Ranks must not be negative. */
public interface FreezeRank {
    double rank(LeafView learningLeaf);
}
