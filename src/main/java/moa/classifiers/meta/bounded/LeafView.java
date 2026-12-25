package moa.classifiers.meta.bounded;

import moa.classifiers.trees.HoeffdingTree;

/** What a policy may know about one leaf. Read-only: a policy can look, it cannot charge memory, freeze or wake. One object is reused; do not keep it. */
public final class LeafView {
    private HoeffdingTree.Node node; private BoundedTree tree; private long grace;
    /** For measuring the base without the model: lets go of the leaf it last looked at. */
    void clear() { this.node = null; this.tree = null; }
    LeafView at(HoeffdingTree.Node n, BoundedTree t, long grace) { this.node = n; this.tree = t; this.grace = grace; return this; }
    private HoeffdingTree.ActiveLearningNode active() { return (HoeffdingTree.ActiveLearningNode) this.node; }
    private LeafBlock block() { return (LeafBlock) (Object) StoredHoeffdingTree.observers(active()); }

    /** True while the leaf learns; false while it is frozen. */
    public boolean learning() { return this.node instanceof HoeffdingTree.ActiveLearningNode; }
    /** Weight outside the majority class: what a split of this leaf could still correct. */
    public double usefulness() { return this.node.calculatePromise(); }
    /** Woken by the memory limit and not yet through its first split check. */
    public boolean woken() { return block().woken; }
    /** Has it stored any record since it started to learn. */
    public boolean hasRecords() { return block().att != null; }
    public double weightSinceSplitCheck() { HoeffdingTree.ActiveLearningNode a = active(); return a.getWeightSeen() - a.getWeightSeenAtLastSplitEvaluation(); }
    /** Weight between two split checks in this leaf's tree. */
    public long gracePeriod() { return this.grace; }
    /** Bytes of its statistics. */
    public double statisticsBytes() { return this.tree.extraOf(this.node); }
    /** Bytes in lists of attributes with many values (they grow with the values seen). */
    public long listBytes() { return block().listsBytes(); }
    /** Bytes the budget gets back if this leaf is frozen. */
    public long bytesFreedIfFrozen() { return this.tree.freedByFreezing(this.node); }
}
