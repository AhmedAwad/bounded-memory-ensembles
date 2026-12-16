package moa.classifiers.meta.bounded;

import java.util.List;
import java.util.Locale;
import moa.classifiers.Classifier;
import moa.classifiers.trees.HoeffdingTree;
import moa.core.SizeOf;

/** Diagnostic only: compares the ledger's parts with the true sizes of the objects they stand for. */
public final class LedgerProbe {
    public static void report(Classifier c, List<HoeffdingTree> trees, StatStore s) {
        long whole = SizeOf.fullSizeOf(c), sumTrees = 0, ledNodes = 0, act = 0, inact = 0, split = 0, nAct = 0, nIn = 0, nSplit = 0, bare = 0; int nt = 0;
        long obsNum = 0, obsNom = 0, nNum = 0, nNom = 0, nodeOnly = 0;
        for (HoeffdingTree h : trees) {
            if (!(h instanceof StoredHoeffdingTree) && !(h instanceof StoredARFTree)) continue; nt++;
            sumTrees += SizeOf.fullSizeOf(h);
            int key = h instanceof StoredARFTree ? ((StoredARFTree) h).treeKey : ((StoredHoeffdingTree) h).treeKey;
            StatStore.TreeRec r = s.trees.get(key); if (r != null) ledNodes += r.bytes;
            for (HoeffdingTree.FoundNode f : ((BoundedTree) h).learningNodes()) {
                long z = SizeOf.fullSizeOf(f.node);
                if (f.node instanceof HoeffdingTree.ActiveLearningNode) { act += z; nAct++;
                    moa.core.AutoExpandVector<moa.classifiers.core.attributeclassobservers.AttributeClassObserver> v = StoredHoeffdingTree.observers((HoeffdingTree.ActiveLearningNode) f.node);
                    long o = 0; if (v != null) for (Object x : v) if (x != null) { long q = SizeOf.fullSizeOf(x); o += q; if (x instanceof StoredNumericObserver) { obsNum += q; nNum++; } else { obsNom += q; nNom++; } }
                    nodeOnly += z - o; }
                else { inact += z; nIn++; }
            }
        }
        System.out.printf(Locale.ROOT, "LEDGERPROBE,trees=%d,true_model=%d,store=%d,ledger_nodes=%d,ledger_store=%d,sum_tree_sizes=%d,outside_trees=%d,"
            + "active_leaves=%d,avg_active_true=%.0f,leaf0_unit=%.0f,avg_leaf_without_observers=%.0f,num_obs=%d,avg_num_obs=%.0f,nom_obs=%d,avg_nom_obs=%.0f,"
            + "inactive_leaves=%d,avg_inactive_true=%.0f,inleaf0_unit=%.0f,shell=%d%n",
            nt, whole, s.bytes(), ledNodes, 16L * s.cap, sumTrees, whole - sumTrees, nAct, nAct > 0 ? (double) act / nAct : 0, (double) Math.max(StoredHoeffdingTree.LEAF0, StoredARFTree.LEAF0),
            nAct > 0 ? (double) nodeOnly / nAct : 0, nNum, nNum > 0 ? (double) obsNum / nNum : 0, nNom, nNom > 0 ? (double) obsNom / nNom : 0,
            nIn, nIn > 0 ? (double) inact / nIn : 0, (double) Math.max(StoredHoeffdingTree.INACTIVE, StoredARFTree.INACTIVE), s.shell);
    }
}
