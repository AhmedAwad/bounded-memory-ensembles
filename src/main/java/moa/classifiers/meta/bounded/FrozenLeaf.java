package moa.classifiers.meta.bounded;

import moa.classifiers.trees.HoeffdingTree;

/** An inactive leaf frozen by the forest-wide limit (MOA's InactiveLearningNode, no extra fields): MOA's own per-tree manager must not reactivate it. */
public class FrozenLeaf extends HoeffdingTree.InactiveLearningNode {
    private static final long serialVersionUID = 1L;
    public FrozenLeaf(double[] dist) { super(dist); }
}
