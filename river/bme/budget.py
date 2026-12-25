"""One memory budget for a whole River model built from block trees. Version 2: counted by parts.

Base (fixed): a byte count kept for the whole model, in PARTS, each with its own rule:

  arrays   the leaves' statistics arrays                      exact formula, at every change
  counts   the leaves' class-count lists                      measured before and after every change
  leaf     the leaf objects and the numbers they hold         measured before and after; one number at its ceiling
  split    split nodes                                        formula at creation; a multiway node's growth is measured
  schema   canonical objects, value codes, layouts            measured before and after, at the event
  trees    the trees themselves                               measured when River creates one
  small    detectors, metrics, the model's own lists          measured at the audit + an allowance until the next one
  own      this object                                        measured at the audit + an allowance

Two rules only. Where the code is ours the count is ASKED BEFORE anything may grow: a leaf's statistics, a split,
a child for a nominal value not seen before, a wake. Where River creates the object the growth is COUNTED AT THE EVENT
AND ROOM IS MADE AT ONCE: a tree, a class row added by a prediction-time query, a table that doubles. The reserve kept
free is the largest single event of that second kind, not a sum over trees.

When a request does not fit, the least useful active leaves of the whole model are frozen (arrays released, class
counts kept, so they still predict) down to the low level; frozen leaves are woken in rounds while there is room.
Leaves are chosen by two walks over usefulness ranges (66 power-of-two ranges, then 64 parts of the cut range), not
by sorting. If nothing can be freed, no walk is made. floor = count - arrays - reservations: what freezing cannot give.

AUDIT every `audit_every` records, at records 1, 2, 4, ... 512 and whenever the set of trees changes: every part is
counted again FROM THE STATE of the model (recount) and compared with the running part counters; the total is compared
with River's own measurement. The part-by-part comparison with measured parts is in verify.py.

Policies (one object per slot, chosen by the caller): WakeCost (1), WakeAdmission (2), FreezeRank (3),
WokenProtection (4), Levels (5). A policy only chooses; freezing, waking and every fit check are done here.
"""
from __future__ import annotations

import gc
import math
import pickle
import sys
import types

from river.tree.nodes.branch import DTBranch

from .block import COMPACT, EMPTY, Schema, branch_bytes, nbytes

PARTS = ("arrays", "counts", "leaf", "split", "schema", "trees", "small", "own")
DETECTOR_ALLOWANCE = 1536     # bytes one drift detector may gain between two audits (measured: 927 in its first 1,000 records)
OWN_ALLOWANCE = 1024
# a Python dictionary built by inserts grows at insert number floor(2^k * 2/3) + 1 (measured: 6, 11, 22, ... 10,923, 21,846)
AUDIT_WALK = __import__("os").environ.get("BME_AUDIT_WALK") == "1"            # test switch (v2 behaviour)
AUDIT_ON_CHANGE = __import__("os").environ.get("BME_AUDIT_ON_CHANGE") == "1"  # test switch (v2 behaviour)
_GROW = frozenset((2 ** k * 2) // 3 for k in range(3, 48))


def metric_allowance(classes: int) -> int:
    """Bytes one metric may gain (pairs of true and predicted class). Measured gain from empty: 1,216 B with 2 classes,
    1,644 with 3, 5,116 with 7, 44,828 with 23; this is above all four."""
    c = max(2, classes)
    return 100 * c * c + 400 * c + 64


# ---------------------------------------------------------------- policies
class FullBlockWakeCost:
    """Slot 1, idea 1: a leaf is woken only if the block it had when frozen fits; that many bytes are held for it."""
    def cost(self, leaf):
        return leaf.fz


class EmptyWakeCost:
    """Slot 1, base alone: a woken leaf is counted at nothing."""
    def cost(self, leaf):
        return 0


class AdmitAll:
    """Slot 2: every frozen leaf may be woken, most useful first."""
    def admit(self, usefulness, budget):
        return True


class AdmitAboveLastFrozen:
    """Slot 2, idea 2: only leaves more useful than the most useful leaf frozen since the last round of waking."""
    def admit(self, usefulness, budget):
        return budget.frozen_level < 0 or usefulness > budget.frozen_level


class LeastUsefulFirst:
    """Slot 3: rank for freezing = usefulness (weight outside the majority class, River's 'promise')."""
    def rank(self, usefulness, freed):
        return usefulness


class ProtectForGracePeriod:
    """Slot 4: a woken leaf is frozen only as a last resort until it has seen one grace period of weight."""
    def protected(self, leaf, tree):
        return leaf._wk is not None and leaf.total_weight - leaf._wk < tree.grace_period


class NoProtection:
    def protected(self, leaf, tree):
        return False


class FixedLevels:
    """Slot 5: freeze down to `low` of the budget; wake while at most `low`, up to `high`."""
    def __init__(self, low=0.90, high=0.95):
        self.low, self.high = low, high


class Policies:
    def __init__(self, wake_cost=None, admission=None, freeze_rank=None, protection=None, levels=None):
        self.wake_cost = wake_cost or FullBlockWakeCost()
        self.admission = admission or AdmitAll()
        self.freeze_rank = freeze_rank or LeastUsefulFirst()
        self.protection = protection or ProtectForGracePeriod()
        self.levels = levels or FixedLevels()

    def names(self):
        return "+".join(type(p).__name__ for p in (self.wake_cost, self.admission, self.freeze_rank, self.protection, self.levels))


# ---------------------------------------------------------------- helpers
_SKIP = (type, types.ModuleType, types.FunctionType)


def object_bytes(o) -> int:
    """River's rule for one object: sys.getsizeof, and for a compiled River object at least its pickled length."""
    s = sys.getsizeof(o)
    if type(o).__module__.startswith("river._river_rust."):
        try:
            s = max(s, len(pickle.dumps(o, protocol=pickle.HIGHEST_PROTOCOL)))
        except (pickle.PickleError, TypeError):
            pass
    return s


def local_bytes(obj, stop=()) -> int:
    """River's walk from obj, not entering the objects in `stop`."""
    seen = {id(o) for o in stop}
    seen.discard(id(obj))
    size = 0
    pending = [obj]
    while pending:
        nxt = []
        for o in pending:
            if isinstance(o, _SKIP) or id(o) in seen:
                continue
            seen.add(id(o))
            size += object_bytes(o)
            if not type(o).__module__.startswith("river._river_rust."):
                nxt.extend(gc.get_referents(o))
        pending = nxt
    return size


def group_bytes(roots, stop, seen) -> int:
    """River's walk from the roots with a `seen` set shared between calls; shared small integers are left out."""
    st = {id(o) for o in stop if o is not None} - {id(o) for o in roots}
    size = 0
    pending = list(roots)
    while pending:
        nxt = []
        for o in pending:
            if isinstance(o, _SKIP) or id(o) in seen or id(o) in st:
                continue
            seen.add(id(o))
            if not ((type(o) is int and -5 <= o <= 256) or o is None or o is () or o is True or o is False):
                size += object_bytes(o)
            if not type(o).__module__.startswith("river._river_rust."):
                nxt.extend(gc.get_referents(o))
        pending = nxt
    return size


def nodes_of(tree):
    """(leaves, split nodes) of a tree."""
    leaves, branches = [], []
    root = getattr(tree, "_root", None)
    if root is None:
        return leaves, branches
    stack = [root]
    while stack:
        n = stack.pop()
        if isinstance(n, DTBranch):
            branches.append(n)
            stack.extend(c for c in n.children if c is not None)
        else:
            leaves.append(n)
    return leaves, branches


def _range(u):
    """Usefulness range: 0 for u <= 0, then one range per power of two."""
    if u <= 0:
        return 0
    return max(1, min(65, math.frexp(u)[1] + 1))


class Budget:
    def __init__(self, budget_bytes, policies=None, audit_every=1000, wake_every=1000):
        self.B = int(budget_bytes)
        self.pol = policies or Policies()
        self.audit_every = audit_every
        self.wake_every = wake_every
        self.model = None
        self.schema = None
        self.parts = dict.fromkeys(PARTS, 0)
        self.count = 0            # all parts + reservations
        self.reserved = 0         # bytes held for woken leaves and not yet used
        self.reserve = 4096       # kept free for one event of the kind River makes
        self.step = 0             # largest single event of that kind seen
        self.unit = 0             # bytes of one tree at birth
        self.wmax = 0
        self.emax = 0             # most value entries of one leaf (features that learn their values as they arrive)
        self.dbl = 0              # the next doubling of the largest table of the schema
        self.ntrees = 0
        self.leafobj = 96
        self.n = 0
        self.held = []            # the trees as they were after the last record (read from the model, as the MOA build does)
        self.unit_lo = None       # smallest tree counted at birth: what a dropped tree gives back for its shell
        self.frozen_level = -1.0
        self.floor_max = 0
        self.below_floor_at_start = False
        self.event_gap = dict.fromkeys(PARTS, 0)    # largest (state recount - running counter) per part, at scheduled audits
        self.event_over = dict.fromkeys(PARTS, 0)   # largest (running counter - state recount)
        self.true_above = 0       # largest (River's measurement - state recount), any audit
        self.true_below = 0
        self.stat = dict(member_changes=0, trees_dropped=0, audits=0, freezes=0, wakes=0, make_rooms=0, no_room=0, postponed=0, refused_splits=0,
                         refused_children=0, wake_rounds=0, refrozen_protected=0, admissions_refused=0, starved=0)

    # ---- set-up
    def trees(self):
        m = self.model
        if hasattr(m, "_root"):
            return [m]
        t = list(m)
        bg = getattr(m, "_background", None)
        if bg:
            t += [b for b in bg if b is not None]
        return t

    def attach(self, model):
        self.model = model
        model._budget = self
        trees = self.trees()
        for t in trees:
            t._budget = self
        sch = getattr(model, "_schema", None)
        if sch is None and trees:
            sch = trees[0]._schema
        if sch is None:                       # a forest makes its schema with its first tree: make it now
            sch = model._schema = Schema()
        sch.bud = self
        self.schema = sch
        self.audit(False)
        self.below_floor_at_start = self.count > self.B
        return model

    # ---- the count from the state of the model: the definition the running counters must follow
    def schema_bytes(self):
        s = self.schema
        b = local_bytes(s, stop=[o for o in (self, self.model, s.code, s.vals, s.objs, s.tups, s.shapes, s.layouts, s.domain, s.dindex, s.dsets, s.order, s.index, s.npos) if o is not None and o != ()])
        b += s.order_bytes()
        data = s.layouts.data      # the weak table itself; its entries (key tuple, weak reference) are in Layout.own_bytes
        b += local_bytes(s.layouts, stop=list(data.keys()) + list(data.values()) + [self, self.model])
        b += sys.getsizeof(s.code) + sys.getsizeof(s.vals)
        for v, c in s.code.items():
            b += sys.getsizeof(v) + nbytes(c)
        b += sys.getsizeof(s.objs) + sum(sys.getsizeof(o) for o in s.objs)
        b += sys.getsizeof(s.tups) + sum(sys.getsizeof(t) for t in s.tups)
        b += sys.getsizeof(s.shapes)
        for use in s.shapes.values():      # kind patterns in use, at the bytes counted when each came into use
            b += use[1]
        b += s.domain_bytes()
        for lay in list(s.layouts.values()):
            b += lay.own_bytes()
        return b + local_bytes(EMPTY)

    def tree_bytes(self, t):
        """A tree without its nodes; its three running numbers are counted at 32 B each whatever they are now."""
        stop = [self, self.schema, self.model, getattr(t, "_root", None), getattr(t, "rng", None), t.nominal_attributes]
        b = local_bytes(t, stop=[o for o in stop if o is not None and o is not t])
        for v in (t._n_active_leaves, t._n_inactive_leaves, t._train_weight_seen_by_model):
            b += 32 - nbytes(v)
        return b

    def small_bytes(self):
        m = self.model
        if hasattr(m, "_root"):
            return 0
        b = local_bytes(m, stop=self.trees() + [self, self.schema])
        n_det = sum(len(getattr(m, a, None) or ()) for a in ("_warning_detectors", "_drift_detectors"))
        return b + n_det * DETECTOR_ALLOWANCE + len(getattr(m, "_metrics", None) or ()) * metric_allowance(self.classes())

    def classes(self):
        return max((len(getattr(t, "classes", ())) for t in self.trees()), default=0)

    def _set_reserve(self):
        """Kept free for ONE event of the kind River makes, or a shared table makes, after the fact:
        a tree; a class row added by a prediction-time query (one row, and one more column in every value entry of the
        leaf); the next doubling of the largest table of the schema (a dictionary about doubles, a list gains an
        eighth); small growths counted once per tree in one record; twice the largest other such event seen."""
        s = self.schema
        g = sys.getsizeof
        self.dbl = 3 * max(g(s.code), g(s.objs), g(s.tups), g(s.shapes), g(s.layouts.data)) // 2 + g(s.vals) // 8
        self.reserve = 4096 + 384 * self.ntrees + self.unit + 8 * (self.wmax + self.emax) + 2 * self.step + self.dbl

    def recount(self):
        p = dict.fromkeys(PARTS, 0)
        trees = self.trees()
        for t in trees:
            leaves, branches = nodes_of(t)
            for leaf in leaves:
                a, c, o = leaf._parts()
                p["arrays"] += a
                p["counts"] += c
                p["leaf"] += o
            for b in branches:
                p["split"] += branch_bytes(b)
        p["schema"] = self.schema_bytes()
        # the model's own things, then the trees' shells, in ONE walk: what trees share with the model or with each
        # other (settings, strings) is counted once, as River's walk does
        m = self.model
        # what the schema owns (feature names, labels) is not counted again when a tree or the model also points at it
        seen: set = {id(o) for o in self.schema.objs}
        if not hasattr(m, "_root"):
            n_det = sum(len(getattr(m, a, None) or ()) for a in ("_warning_detectors", "_drift_detectors"))
            p["small"] = (group_bytes([m], trees + [self, self.schema], seen) + n_det * DETECTOR_ALLOWANCE
                          + len(getattr(m, "_metrics", None) or ()) * metric_allowance(self.classes()))
        b = 0
        lo = None
        for t in trees:
            one = group_bytes([t], [self, self.schema, m, getattr(t, "_root", None)], seen)
            for v in (t._n_active_leaves, t._n_inactive_leaves, t._train_weight_seen_by_model):
                one += 32 - nbytes(v)
            b += one
            if lo is None or one < lo:
                lo = one
        p["trees"] = b
        # the smallest amount this count holds for one tree (what trees share is counted with the first that has it):
        # a dropped tree never gives back more than this
        if lo is not None and (self.unit_lo is None or lo < self.unit_lo):
            self.unit_lo = lo
        # 7,336: Python's 262 shared small integers, which the walk counts once wherever it meets them;
        # 112: None, the empty tuple and the two booleans, the same
        p["own"] = local_bytes(self, stop=[m, self.schema] + trees) + OWN_ALLOWANCE + 7336 + 112
        return p

    def audit(self, scheduled=True):
        new = self.recount()
        if scheduled and self.stat["audits"]:
            for k in PARTS:
                g = new[k] - self.parts[k]
                if g > self.event_gap[k]:
                    self.event_gap[k] = g
                if -g > self.event_over[k]:
                    self.event_over[k] = -g
        self.parts = new
        # N11: the reservations as the leaves hold them now (a dropped tree takes those of its woken leaves with it).
        # Done here and not in recount, which must leave this object as it found it (the verifier calls it too).
        trees = self.trees()
        rs = 0
        for t in trees:
            for leaf in nodes_of(t)[0]:
                rs += leaf._rs
        if rs != self.reserved:
            self.reserved = rs
        self.ntrees = len(trees)
        self.count = sum(new.values()) + self.reserved
        if AUDIT_WALK:            # test switch: River's walk of the whole model inside the audit, as build v2 did
            gap = self.model._raw_memory_usage - sum(new.values())
            if gap > self.true_above:
                self.true_above = gap
            if -gap > self.true_below:
                self.true_below = -gap
        self.stat["audits"] += 1
        self.held = trees
        for t in trees:           # one member's own size, measured on the real members (a small walk per tree, no nodes)
            u = self.tree_bytes(t)
            if u > self.unit:
                self.unit = u
        self._set_reserve()
        f = self.floor()
        if f > self.floor_max:
            self.floor_max = f

    def floor(self):
        return self.count - self.parts["arrays"] - self.reserved

    def cap(self):
        return self.B - self.reserve

    def after_record(self):
        self.n = n = self.n + 1
        trees = self.trees()
        held = self.held
        if len(trees) != len(held):
            self._members_changed(trees, held)
        else:
            for a, b in zip(trees, held):
                if a is not b:
                    self._members_changed(trees, held)
                    break
        if n % self.audit_every == 0 or (n <= 512 and n & (n - 1) == 0):
            self.audit()
        if n % self.wake_every == 0:
            self.wake_round()

    def _members_changed(self, trees, held):
        """The set of trees changed during this record. As in the MOA build, the members are READ from the model once
        per record and the count follows the difference; the full recount stays with the scheduled audit.
        A tree River created was counted when it was born (tree_born). A tree that is no longer held gives back what
        is counted for it: its leaves (the three parts and their reservations), its split nodes, and for its shell
        the smallest tree counted at birth (never more than was counted for it)."""
        if AUDIT_ON_CHANGE:       # test switch: build v2's behaviour
            self.audit(False)
            return
        now = {id(t) for t in trees}
        p = self.parts
        for t in held:
            if id(t) in now:
                continue
            leaves, branches = nodes_of(t)
            a = c = o = rs = sp = 0
            for leaf in leaves:
                la, lc, lo = leaf._parts()
                a += la
                c += lc
                o += lo
                rs += leaf._rs
            for b in branches:
                sp += branch_bytes(b)
            sh = self.unit_lo or 0
            p["arrays"] -= a
            p["counts"] -= c
            p["leaf"] -= o
            p["split"] -= sp
            p["trees"] -= sh
            self.reserved -= rs
            self.count -= a + c + o + sp + sh + rs
            self.stat["trees_dropped"] += 1
        self.held = trees
        self.ntrees = len(trees)
        self.stat["member_changes"] += 1
        self._set_reserve()
        f = self.floor()
        if f > self.floor_max:
            self.floor_max = f

    # ---- running counters
    def grow(self, part, d):
        """Growth that is counted at the event (River made it, or a shared table grew)."""
        self.parts[part] += d
        self.count += d
        if d > self.step:
            self.step = d
        if part == "schema":          # a table may have grown: the reserve follows the largest one
            self._set_reserve()
        elif d >= self.step:
            self.reserve = 4096 + 384 * self.ntrees + self.unit + 8 * (self.wmax + self.emax) + 2 * self.step + self.dbl

    def give_back(self, part, d):
        self.parts[part] -= d
        self.count -= d

    def settle(self, requester):
        if self.count > self.cap():
            self.make_room(0, requester)

    def grew(self, leaf, d):
        """A leaf's arrays grew by d: its reservation is used first."""
        self.parts["arrays"] += d
        rs = leaf._rs
        if rs and d > 0:
            use = d if d < rs else rs
            leaf._rs = rs - use
            self.reserved -= use
            d -= use
        self.count += d

    def leaf_born(self, leaf):
        a, c, o = leaf._parts()
        p = self.parts
        p["arrays"] += a
        p["counts"] += c
        p["leaf"] += o
        self.count += a + c + o
        if o > self.leafobj:
            self.leafobj = o

    def leaf_delta(self, leaf, da, dc, do):
        """Growth of a leaf noted at the points where it happened (arrays, class counts, the object and its numbers)."""
        if da:
            if leaf._rs:
                r0 = nbytes(leaf._rs)
                self.grew(leaf, da)
                do += nbytes(leaf._rs) - r0        # the reservation's own number
            else:
                self.grew(leaf, da)
        if dc:
            self.parts["counts"] += dc
            self.count += dc
        if do:
            self.parts["leaf"] += do
            self.count += do

    def leaf_changed(self, leaf, p0):
        a, c, o = leaf._parts()
        da = a - p0[0]
        if da > 0:
            if leaf._rs:
                self.grew(leaf, da)
                o = leaf._obytes()
            else:
                self.grew(leaf, da)
        elif da:
            self.parts["arrays"] += da
            self.count += da
        d = c - p0[1]
        if d:
            self.parts["counts"] += d
            self.count += d
        d = o - p0[2]
        if d:
            self.parts["leaf"] += d
            self.count += d

    def leaf_gone(self, leaf):
        a, c, o = leaf._parts()
        rs = leaf._rs
        p = self.parts
        p["arrays"] -= a
        p["counts"] -= c
        p["leaf"] -= o
        self.reserved -= rs
        self.count -= a + c + o + rs

    def split_done(self, leaf, branch):
        self.leaf_gone(leaf)
        d = branch_bytes(branch)
        self.parts["split"] += d
        self.count += d

    def tree_born(self, t):
        b = self.tree_bytes(t)
        if self.unit_lo is None or b < self.unit_lo:
            self.unit_lo = b
        # A tree grows a little after its birth (its first records). As in the MOA build, a new member is counted at
        # the size of a real, grown member: the largest tree measured at an audit, when that is more than this one now.
        if b > self.unit:
            self.unit = b
        else:
            b = self.unit
        self.parts["trees"] += b
        self.count += b
        self.ntrees += 1
        self._set_reserve()
        if self.model is not None and self.held:
            self.settle(None)

    # ---- asked before growth
    def _fits(self, need, held, requester):
        if need <= held + self.cap() - self.count:
            return True
        self.make_room(need - held, requester)
        return need <= held + self.cap() - self.count

    def admit(self, leaf, x, y, tree):
        lay = leaf.lay
        w = lay.width
        if w == 0:
            # the leaf's first record: the size of its first class row is worked out from the kinds of its features
            # (a flat bound per feature refused leaves that would have fitted, on a stream with 499 features)
            sch, nomattr = self.schema, tree.nominal_attributes
            code = sch.code
            wd = dn = nsp = newv = 0
            feats = leaf._features(x, tree)
            if type(feats) is not list:
                feats = list(feats)
            fi = leaf.feature_indices
            comp = COMPACT and (len(feats) == len(fi) if fi else True) and all(v is not None for _, v in feats)
            for name, v in feats:
                kd = sch.kind(name, v, nomattr)
                if kd == 0:
                    wd += 4 if comp else 5
                elif kd < 0:
                    wd += 0 if comp else 1
                    nsp += 1
                    if v is not None and v not in code:
                        newv += sys.getsizeof(v) + 28
                else:
                    wd += kd if comp else 1 + kd
                    dn += kd
            wd += comp
            if wd > self.wmax:
                self.wmax = wd
            if nsp > self.emax:
                self.emax = nsp
            g = 8 * wd + 400 + dn + 40 * nsp + newv
            g += self._layout_request(leaf, feats, tree, wd, comp)
        else:
            if w > self.wmax:
                self.wmax = w
            g = 0
            nk = leaf.nk
            if y not in leaf.cl:
                g = 8 * w + 8 + (8 * len(nk) if nk is not None else 0)
            nn = lay.nsp               # nominal features that learn their values as they arrive
            if nn:
                g += nn * (24 + 8 * len(leaf.cl)) + (264 if nk is None else 0)
                e = nn + (len(nk) if nk is not None else 0)
                if e > self.emax:
                    self.emax = e
                code = self.schema.code          # a value new to the schema: its object and its code, counted there
                nom = lay.nom
                for s, name in enumerate(lay.names):
                    if nom[s] < 0:
                        v = x.get(name)
                        if v is not None and v not in code:
                            g += sys.getsizeof(v) + 28
            if g == 0:
                return True
        if self._fits(g, leaf._rs, leaf):
            return True
        self.stat["postponed"] += 1
        if self.parts["arrays"] + self.reserved == 0:
            self.stat["starved"] += 1       # no leaf holds statistics and this one's first row does not fit: below the floor
        return False

    def _layout_request(self, leaf, feats, tree, wd, comp):
        """Bytes the schema will gain when this leaf's layout does not exist yet: the layout, its kind pattern, and
        feature names not yet kept. Asked together with the leaf's first row, so that a leaf whose layout does not fit
        is not started (found on a 499-feature stream: one layout and its pattern are 0.1 MB)."""
        sch, nomattr = self.schema, tree.nominal_attributes
        objs = sch.objs
        names, kinds, new_names = [], [], 0
        for name, v in feats:
            c = objs.get(name)
            if c is None:
                new_names += sys.getsizeof(name) + 104
                c = name
            names.append(c)
            kinds.append(sch.kind(name, v, nomattr))
        m = len(names)
        kinds = tuple(kinds)
        if (tuple(names), kinds, comp) in sch.layouts:
            return new_names
        b = new_names + 96 + 40 + 8 * m + 152 + 232
        if comp:
            if sch.index is not None:
                b += 40 + 36 * m               # the positions of the leaf's features and their integers
        elif m > 8:
            b += 104 * m                       # the layout's own name dictionary and its integers
        if ((kinds, True) if comp else kinds) not in sch.shapes:
            b += 4 * (40 + 8 * m) + 56 * m + 96 + 8 * wd + 300
        return b

    def admit_split(self, leaf, decision, tree):
        k = len(decision.children_stats)
        c = max((len(d) for d in decision.children_stats), default=0)
        cost = 700 + k * (self.leafobj + 120 + 40 * c)
        if decision.multiway_split:
            cost += 232 + k * 144
        a, cc, o = leaf._parts()
        if self._fits(cost, a + cc + o + leaf._rs, leaf):
            return True
        self.stat["refused_splits"] += 1
        return False

    def admit_child(self, branch):
        """A child for a nominal value not seen before at this split node: asked through max_branches()."""
        need = self.leafobj + 256
        m = branch._mapping
        if len(m) in _GROW:                      # the next insert about doubles the node's value dictionary
            need += 3 * sys.getsizeof(m) // 2
        ch = branch.children
        n = len(ch)
        if n == (sys.getsizeof(ch) - 56) // 8:   # the children list is full: it gains about an eighth
            need += n + 64
        code = self.schema.code                  # the value may be new to the schema too
        if len(code) in _GROW:
            need += 3 * sys.getsizeof(code) // 2
        if self._fits(need, 0, None):
            return True
        self.stat["refused_children"] += 1
        return False

    # ---- freezing
    def _freeze(self, leaf, tree, usefulness):
        p0 = leaf._parts()
        rs = leaf._rs
        leaf.deactivate()
        leaf.fz = p0[0]
        leaf._rs = 0
        leaf._wk = None
        self.reserved -= rs
        self.count -= rs
        self.leaf_changed(leaf, p0)
        tree._n_active_leaves -= 1
        tree._n_inactive_leaves += 1
        self.stat["freezes"] += 1
        if usefulness > self.frozen_level:
            self.frozen_level = usefulness
        return p0[0] + rs

    def make_room(self, need, requester):
        """Freeze the least useful active leaves of the whole model, down to the low level and at least `need`."""
        target = max(self.count - self.pol.levels.low * self.B, need - (self.cap() - self.count))
        if target <= 0:
            return
        own = 0
        if requester is not None and hasattr(requester, "_abytes"):
            own = requester._abytes() + requester._rs
        if self.parts["arrays"] + self.reserved - own <= 0:
            self.stat["no_room"] += 1               # nothing that freezing could give: no walk
            return
        self.stat["make_rooms"] += 1
        rank, prot = self.pol.freeze_rank.rank, self.pol.protection.protected
        hist = [0] * 66
        trees = [t for t in self.trees() if getattr(t, "_root", None) is not None]
        for t in trees:                                     # walk 1: bytes that each usefulness range would free
            for leaf in t._root.iter_leaves():
                if leaf.lay is None or leaf is requester:
                    continue
                b = leaf._abytes() + leaf._rs
                if b and not prot(leaf, t):
                    hist[_range(rank(leaf.calculate_promise(), b))] += b
        cut, acc = 66, 0
        for j in range(66):
            acc += hist[j]
            if acc >= target:
                cut = j
                break
        freed = 0
        edge = []
        for t in trees:                                     # walk 2: freeze the ranges below the cut, keep the cut range
            for leaf in t._root.iter_leaves():
                if leaf.lay is None or leaf is requester:
                    continue
                b = leaf._abytes() + leaf._rs
                if not b or prot(leaf, t):
                    continue
                u = leaf.calculate_promise()
                j = _range(rank(u, b))
                if j < cut:
                    freed += self._freeze(leaf, t, u)
                elif j == cut:
                    edge.append((u, leaf, t))
        if freed < target and edge:                         # the cut range, in 64 parts, least useful part first
            lo = 0.0 if cut < 2 else 2.0 ** (cut - 2)
            width = (2.0 ** (cut - 1) - lo) / 64 if cut >= 2 else 1.0
            parts = [[] for _ in range(64)]
            for u, leaf, t in edge:
                parts[min(63, max(0, int((rank(u, 1) - lo) / width)))].append((u, leaf, t))
            for part in parts:
                for u, leaf, t in part:
                    if freed >= target:
                        break
                    freed += self._freeze(leaf, t, u)
                if freed >= target:
                    break
        if freed < target:                                  # last resort: protected leaves
            for t in trees:
                for leaf in t._root.iter_leaves():
                    if freed >= target:
                        return
                    if leaf.lay is None or leaf is requester or not (leaf._abytes() + leaf._rs):
                        continue
                    freed += self._freeze(leaf, t, leaf.calculate_promise())
                    self.stat["refrozen_protected"] += 1

    # ---- waking
    def wake_round(self):
        lv = self.pol.levels
        if self.count > lv.low * self.B:
            self.frozen_level = -1.0
            return
        self.stat["wake_rounds"] += 1
        room = lv.high * self.B - self.count
        cost, admit = self.pol.wake_cost.cost, self.pol.admission.admit
        hist = [0] * 66
        cand = [[] for _ in range(66)]
        for t in self.trees():
            if getattr(t, "_root", None) is None:
                continue
            for leaf in t._root.iter_leaves():
                if leaf.lay is None and leaf.fz is not None and leaf.depth < t.max_depth:
                    u = leaf.calculate_promise()
                    if not admit(u, self):
                        self.stat["admissions_refused"] += 1
                        continue
                    j = _range(u)
                    hist[j] += cost(leaf) + 64
                    cand[j].append((u, leaf, t))
        for j in range(65, -1, -1):                         # most useful range first
            if not cand[j]:
                continue
            if hist[j] > room and len(cand[j]) > 1:         # the range that does not fit whole: 64 parts, most useful first
                lo = 0.0 if j < 2 else 2.0 ** (j - 2)
                width = (2.0 ** (j - 1) - lo) / 64 if j >= 2 else 1.0
                parts = [[] for _ in range(64)]
                for u, leaf, t in cand[j]:
                    parts[min(63, max(0, int((u - lo) / width)))].append((u, leaf, t))
                order = [e for part in reversed(parts) for e in part]
            else:
                order = cand[j]
            for u, leaf, t in order:
                c = cost(leaf)
                if c + 64 > room:
                    continue
                p0 = leaf._parts()
                leaf.fz = None
                leaf.lay = EMPTY
                leaf._rs = c
                leaf._wk = leaf.total_weight
                self.leaf_changed(leaf, p0)
                self.count += c
                self.reserved += c
                room -= c + 64
                t._n_active_leaves += 1
                t._n_inactive_leaves -= 1
                self.stat["wakes"] += 1
            if hist[j] > room:
                break
        self.frozen_level = -1.0

    def line(self):
        s = self.stat
        return (f"BUDGET,budget={self.B},count={self.count},reserved={self.reserved},reserve={self.reserve},unit={self.unit},"
                f"floor_now={self.floor()},floor_max_at_audit={self.floor_max},below_floor_at_start={int(self.below_floor_at_start)},"
                f"policies={self.pol.names()},audits={s['audits']},member_changes={s['member_changes']},trees_dropped={s['trees_dropped']},freezes={s['freezes']},wakes={s['wakes']},"
                f"make_rooms={s['make_rooms']},no_room={s['no_room']},wake_rounds={s['wake_rounds']},postponed={s['postponed']},"
                f"refused_splits={s['refused_splits']},refused_children={s['refused_children']},refrozen_protected={s['refrozen_protected']},"
                f"admissions_refused={s['admissions_refused']},starved={s['starved']},true_above_state_max={self.true_above},state_above_true_max={self.true_below}\n"
                f"PARTS," + ",".join(f"{k}={v}" for k, v in self.parts.items()) + "\n"
                f"EVENTGAP_state_above_running," + ",".join(f"{k}={v}" for k, v in self.event_gap.items()) + "\n"
                f"EVENTGAP_running_above_state," + ",".join(f"{k}={v}" for k, v in self.event_over.items()))
