package moa.classifiers.meta.bounded;

/** A woken leaf is counted at the average statistics of the leaves learning now, and nothing is reserved (prototype v6). */
public final class EmptyWakeCost implements WakeCost {
    private double sum, n, avg;
    @Override public void begin() { this.sum = 0; this.n = 0; }
    @Override public void observe(LeafView leaf) { this.sum += leaf.statisticsBytes(); this.n++; }
    private void average() { this.avg = this.n > 0 ? this.sum / this.n : -1; }
    @Override public long reserved(ForestView f) { return 0; }
    @Override public double fitting(ForestView f, double free) { average(); return (free - Math.max(0, this.avg)) / f.emptyLeaf(); }
    @Override public double needed(ForestView f) { return this.avg < 0 ? f.firstLeaf() : f.leafWith(this.avg); }
    @Override public double heldBack(ForestView f) { return 0; }
}
