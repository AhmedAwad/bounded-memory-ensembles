package moa.classifiers.meta.bounded;

/** Idea 1: a leaf is woken only if its FULL block fits. The block is reserved at waking; lists of many-valued attributes,
 *  which cannot be known in advance, are held back at the average of leaves that are past their first split check (prototype v7). */
public final class FullBlockWakeCost implements WakeCost {
    private double sum, n, perList;
    @Override public void begin() { this.sum = 0; this.n = 0; }
    @Override public void observe(LeafView leaf) { if (!leaf.woken() && leaf.hasRecords()) { this.sum += leaf.listBytes(); this.n++; } }   // fresh leaves would pull the average down
    @Override public long reserved(ForestView f) { return f.fullBlock(); }
    @Override public double fitting(ForestView f, double free) { this.perList = this.n > 0 ? this.sum / this.n : 0; return free / (f.emptyLeaf() + f.fullBlock() + this.perList); }
    @Override public double needed(ForestView f) { return f.emptyLeaf() + f.fullBlock() + this.perList; }
    @Override public double heldBack(ForestView f) { return this.perList; }
}
