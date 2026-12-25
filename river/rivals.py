"""Rivals for the River grid, on STOCK River trees (Python tree), at the same budget as ours.

LeafCap: the River counterpart of the MOA rival of 13 Dec (archive/src_before_batch/LeafCap.java). One budget for the
whole model with stock storage. Every `every` records the true size of the model is measured (River's own walk);
above the budget, the least promising active leaves of all trees are deactivated (River's promise: weight outside the
majority class), measuring again, up to 8 rounds; below it, the most promising inactive leaves are activated while the
estimate (mean size of up to 30 active leaves) fits. River's own routine that activates leaves again after every split
is replaced for this rival by one that activates only the leaves River itself deactivated (its pre-pruning), not the
ones the cap froze (stock's routine would undo the cap); nothing else in River is changed.

River's own limit needs no code: max_size = budget / trees (MiB) and memory_estimate_period = 100, as "-m budget/trees
-e 100" in the MOA grid.
"""
import math

from river.tree.hoeffding_tree import HoeffdingTree
from river.tree.utils import calculate_object_size


_CAP_FROZEN: set = set()     # ids of the leaves the cap froze; kept outside the model, so not counted in its size


def switch_off_rivers_reactivation():
    """Stock River, after every split, activates again every inactive leaf of the tree (on any stream shorter than its
    size-check period): that is how leaves deactivated by its pre-pruning come back. Kept for those; the leaves the cap
    froze are left alone. (Switching the routine off altogether left pre-pruned leaves dead: a single tree whose root
    was pre-pruned never learned again; found by the smoke test, KDDCup and Covertype single tree.)"""
    def enforce(self):
        if self._n_inactive_leaves > 0:
            for leaf in self._root.iter_leaves():
                if not leaf.is_active() and id(leaf) not in _CAP_FROZEN and leaf.depth < self.max_depth:
                    leaf.activate()
                    self._n_active_leaves += 1
                    self._n_inactive_leaves -= 1
    HoeffdingTree._enforce_size_limit = enforce


class LeafCap:
    def __init__(self, budget, every=100):
        self.B, self.every = int(budget), every
        self.checks = self.over_before = self.over_after = self.deactivated = self.reactivated = self.walks = 0
        self.max_over_after = 0.0
        self.counter_mismatch = 0     # checks at which a tree's own count of active / inactive leaves was not the real one
        self.max_before = 0

    def enforce(self, model, trees):
        """Returns the size before enforcement (the peak actually reached)."""
        before = size = model._raw_memory_usage
        self.checks += 1
        self.walks += 1
        self.over_before += before > self.B
        if before > self.max_before:
            self.max_before = before
        active, inactive = [], []
        j = 0                                               # ties are broken by position in the model, not by address
        for t in trees:
            if getattr(t, "_root", None) is None:
                continue
            na = ni = 0
            for leaf in t._root.iter_leaves():
                j += 1
                if leaf.is_active():
                    na += 1
                    active.append((leaf.calculate_promise(), j, leaf, t))
                else:
                    ni += 1
                    inactive.append((leaf.calculate_promise(), j, leaf, t))
            if na != t._n_active_leaves or ni != t._n_inactive_leaves:
                self.counter_mismatch += 1
        live = {id(e[2]) for e in inactive}
        _CAP_FROZEN.intersection_update(live)               # leaves that are gone (their tree was dropped) are forgotten
        per_leaf = 0.0
        if active:
            n = min(30, len(active))
            per_leaf = sum(calculate_object_size(active[i * len(active) // n][2]) for i in range(n)) / n
        if size > self.B:
            active.sort()                                   # least promising first
            i = 0
            for _ in range(8):
                if size <= self.B or i >= len(active):
                    break
                k = max(1, math.ceil((size - self.B) / max(1.0, per_leaf)))
                for _ in range(k):
                    if i >= len(active):
                        break
                    _, _, leaf, t = active[i]
                    i += 1
                    leaf.deactivate()
                    _CAP_FROZEN.add(id(leaf))
                    t._n_active_leaves -= 1
                    t._n_inactive_leaves += 1
                    self.deactivated += 1
                size = model._raw_memory_usage
                self.walks += 1
            if size > self.B:
                self.over_after += 1
                self.max_over_after = max(self.max_over_after, size / self.B)
        elif inactive and per_leaf > 0:
            k = int((self.B - size) // per_leaf)
            if k > 0:
                inactive.sort(key=lambda e: (-e[0], e[1]))  # most promising first
                for _, _, leaf, t in inactive[:k]:
                    if leaf.depth < t.max_depth:
                        leaf.activate()
                        _CAP_FROZEN.discard(id(leaf))
                        t._n_active_leaves += 1
                        t._n_inactive_leaves -= 1
                        self.reactivated += 1
        return before

    def line(self):
        return (f"CAP,checks={self.checks},size_walks={self.walks},over_budget_before_enforcement={self.over_before},over_budget_after_enforcement={self.over_after},"
                f"max_over_ratio={self.max_over_after:.3f},max_before_over_budget={self.max_before / self.B:.3f},"
                f"deactivated={self.deactivated},reactivated={self.reactivated},counter_mismatch={self.counter_mismatch}")
