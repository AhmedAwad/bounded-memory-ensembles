package moa.classifiers.meta.bounded;

/** The leaf that gives up the least usefulness per byte freed is frozen first (cost-aware caching: GreedyDual-Size).
 *  A leaf whose freezing frees nothing is ranked last. */
public final class LeastUsefulPerByteFirst implements FreezeRank {
    @Override public double rank(LeafView leaf) { long b = leaf.bytesFreedIfFrozen(); return b <= 0 ? Double.POSITIVE_INFINITY : leaf.usefulness() / b; }
}
