package moa.classifiers.meta.bounded;

/** The least useful leaf is frozen first. */
public final class LeastUsefulFirst implements FreezeRank {
    @Override public double rank(LeafView leaf) { return leaf.usefulness(); }
}
