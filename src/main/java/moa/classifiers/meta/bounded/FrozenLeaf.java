package moa.classifiers.meta.bounded;

import com.yahoo.labs.samoa.instances.Instance;
import moa.classifiers.trees.HoeffdingTree;

/** An inactive leaf frozen by the forest-wide limit (MOA's InactiveLearningNode, no extra fields): MOA's own per-tree manager must not
 *  reactivate it. It is charged at its real size, which depends on how many classes it has counted; a later class makes it 8 bytes larger. */
public class FrozenLeaf extends HoeffdingTree.InactiveLearningNode {
    private static final long serialVersionUID = 1L;
    public FrozenLeaf(double[] dist) { super(dist); }
    static long BASE = -1;   // bytes without the class counts themselves, measured once
    static long bytes(int classes) { if (BASE < 0) BASE = moa.core.SizeOf.fullSizeOf(new FrozenLeaf(new double[0])) - 16; return BASE + (16 + 8L * classes + 7) / 8 * 8; }
    int classes() { return this.observedClassDistribution.numValues(); }
    long bytes() { return bytes(classes()); }
    @Override public void learnFromInstance(Instance inst, HoeffdingTree ht) {
        int before = classes(); super.learnFromInstance(inst, ht);
        if (classes() != before && ht instanceof BoundedTree) ((BoundedTree) ht).frozenGrew(bytes() - bytes(before));
    }
}
