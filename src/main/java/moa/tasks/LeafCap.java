package moa.tasks;

import moa.classifiers.Classifier;
import moa.classifiers.trees.HoeffdingTree;
import moa.core.SizeOf;
import java.lang.reflect.*;
import java.util.*;

/**
 * Baseline: one memory budget for the whole ensemble with exact counts. At each check the true model size is measured;
 * above the budget, the least promising active leaves of all trees are deactivated (MOA's promise: weight the majority
 * class gets wrong), repeating until the size is under the budget; below it, the most promising inactive leaves are
 * reactivated while the estimated size stays under the budget (as MOA's enforceTrackerLimit does within one tree).
 */
public class LeafCap {
    static Method find, deact, act;
    static { try {
        find = HoeffdingTree.class.getDeclaredMethod("findLearningNodes"); find.setAccessible(true);
        deact = HoeffdingTree.class.getDeclaredMethod("deactivateLearningNode", HoeffdingTree.ActiveLearningNode.class, HoeffdingTree.SplitNode.class, int.class); deact.setAccessible(true);
        act = HoeffdingTree.class.getDeclaredMethod("activateLearningNode", HoeffdingTree.InactiveLearningNode.class, HoeffdingTree.SplitNode.class, int.class); act.setAccessible(true);
    } catch (Exception e) { throw new RuntimeException(e); } }

    long checks = 0, overAfter = 0, deactivated = 0, reactivated = 0; double maxOverAfter = 0;

    static final class Leaf { final HoeffdingTree t; final HoeffdingTree.FoundNode f; final double promise;
        Leaf(HoeffdingTree t, HoeffdingTree.FoundNode f) { this.t = t; this.f = f; this.promise = f.node.calculatePromise(); } }

    /** Returns the size before enforcement (the peak actually reached). */
    long enforce(Classifier c, List<HoeffdingTree> trees, long budget) throws Exception {
        long before = SizeOf.fullSizeOf(c), bytes = before; this.checks++;
        List<Leaf> active = new ArrayList<>(), inactive = new ArrayList<>();
        for (HoeffdingTree t : trees) for (HoeffdingTree.FoundNode f : (HoeffdingTree.FoundNode[]) find.invoke(t)) {
            if (f.node instanceof HoeffdingTree.ActiveLearningNode) active.add(new Leaf(t, f)); else if (f.node instanceof HoeffdingTree.InactiveLearningNode) inactive.add(new Leaf(t, f)); }
        double perLeaf = activeLeafBytes(active);
        if (bytes > budget) {
            active.sort(Comparator.comparingDouble(l -> l.promise)); int i = 0;
            for (int round = 0; round < 8 && bytes > budget && i < active.size(); round++) {
                int k = (int) Math.max(1, Math.ceil((bytes - budget) / Math.max(1, perLeaf)));
                for (int j = 0; j < k && i < active.size(); j++, i++) { Leaf l = active.get(i); deact.invoke(l.t, l.f.node, l.f.parent, l.f.parentBranch); this.deactivated++; }
                bytes = SizeOf.fullSizeOf(c);
            }
            if (bytes > budget) { this.overAfter++; this.maxOverAfter = Math.max(this.maxOverAfter, (double) bytes / budget); }
        } else if (!inactive.isEmpty() && perLeaf > 0) {
            int k = (int) Math.floor((budget - bytes) / perLeaf);
            if (k > 0) { inactive.sort(Comparator.comparingDouble(l -> -l.promise));
                for (int j = 0; j < k && j < inactive.size(); j++) { Leaf l = inactive.get(j); act.invoke(l.t, l.f.node, l.f.parent, l.f.parentBranch); this.reactivated++; } }
        }
        return before;
    }

    /** Mean deep size of up to 30 active leaves (their own counters included). */
    static double activeLeafBytes(List<Leaf> active) {
        if (active.isEmpty()) return 0; int n = Math.min(30, active.size()); long s = 0;
        for (int i = 0; i < n; i++) s += SizeOf.fullSizeOf(active.get(i * active.size() / n).f.node);
        return (double) s / n;
    }

    String line() { return String.format(Locale.ROOT, "CAP,checks=%d,over_budget_after_enforcement=%d,max_over_ratio=%.3f,deactivated=%d,reactivated=%d", this.checks, this.overAfter, this.maxOverAfter, this.deactivated, this.reactivated); }
}
