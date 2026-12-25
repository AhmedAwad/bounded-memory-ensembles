"""Compact leaf storage for River's Python Hoeffding tree (classification). Version 2.

Stock River keeps, in every leaf, a dictionary of class counts and one splitter object per feature, each with
dictionaries per class. Here a leaf keeps:

  sl, sw  the class counts: labels (a tuple shared through the Schema) and their weights (a short list), in the order
          the classes arrived, which is the order of stock's dictionary. `stats` is a read-only dictionary view.
  fx      one array of doubles, one row per class seen by the leaf's statistics, in arrival order (local index k).
          A row holds, per feature slot: numeric -> n, mean, S, min, max (the state of River's Gaussian);
          nominal -> the total weight of the class for that feature (-1.0 = class not yet touched for that feature).
  A nominal feature whose values are DECLARED in the Schema (from an ARFF header) and number at most DENSE = 16 has its
  counts in fx itself: after the class total, one count per declared value, found by index (as in the MOA build), and
  `da` keeps the order in which its values arrived at the leaf. Every other nominal feature (no declaration, as with a
  CSV file, or more values) learns its values as they arrive:
  nk      integer keys (slot << 40 | value code) of the nominal values seen, kept SORTED: a value is found by bisection
          and the values of one feature are one contiguous range (a stream with 499 nominal features was 10 times
          slower than stock with one unsorted array scanned from the start).
  na      the arrival rank of each of those entries: stock breaks ties between "value = v" candidates in the order
          of a Python set filled in arrival order, so that order is kept.
  nc      the class counts of those entries, row by row.

Feature names, kinds and offsets are a Layout shared by leaves with the same features. Labels, feature names and
nominal values are canonical objects kept once in the Schema (one per tree, or per forest).

Predictions and splits are those of stock River: the same arithmetic in the same order. The Gaussian's cdf and log
density are taken from River's own compiled Gaussian, rebuilt from the stored state (checked bit for bit).
Limits, stated: weights must be whole numbers (River's ensembles use Poisson counts) for nominal totals to be the same
sums; GaussianSplitter only; remove_poor_attrs not supported; NaN feature values not supported.

With a Budget attached (tree._budget, see budget.py) every change of a leaf is measured in three parts (arrays, class
counts, the object and its numbers) and reported; growth of the statistics is asked for before it happens.
"""
from __future__ import annotations

import math
import numbers
import sys
import weakref
from array import array
import os

import numpy as np
from bisect import bisect_left

from river._river_rust.stats import RsGaussian
from river.ensemble import BaggingClassifier
from river.forest.adaptive_random_forest import ARFClassifier, BaseTreeClassifier
from river.tree import HoeffdingTreeClassifier
from river.tree.nodes.branch import NominalMultiwayBranch
from river.tree.nodes.htc_nodes import LeafMajorityClass
from river.tree.splitter import GaussianSplitter
from river.tree.utils import BranchFactory

INF = math.inf
_ITEMS = type({}.items())
HALF_LOG_TAU = 0.9189385332046727   # River's constant (rust_src/gaussian.rs)
LEARN_ARRAY_MIN = int(os.environ.get('BME_LEARN_ARRAY_MIN', '16'))   # features from which a class row is updated at once
COMPACT = os.environ.get('BME_COMPACT', '1') == '1'                   # the MOA block (class weight once per row); 0 = rows of build v2
LEARN_ROWS = os.environ.get('BME_LEARN_ROWS', '1') == '1'            # the class row read and written once per record
NB_CHECK = os.environ.get('BME_NB_CHECK') == '1'               # test mode: both paths at every prediction, must be equal
NB_STATS = [0, 0, 0, 0]                                          # scalar calls, array calls, differences (test mode)
if NB_CHECK:
    import atexit
    atexit.register(lambda: print('NBCHECK,checked=%d,mixed_calls=%d,different=%d,numeric_calls=%d' % tuple(NB_STATS), flush=True))
_NUM = array("d", [0.0, 0.0, 0.0, INF, -INF])   # n, mean, S, min, max: min > max means "class absent for this feature"
_NOM = array("d", [-1.0])                        # total weight; < 0 means "class not touched for this feature"
_getsizeof = sys.getsizeof
DENSE = 16                                       # most declared values for one count per value at a fixed place
_ZERO = 0.0                                      # the one object every new Naive Bayes counter starts as
# Growth of the leaf that is learning or predicting now, noted AT THE POINT where it happens (as the MOA build charges a
# block's growth at the event): _G[0] bytes of arrays, _G[1] bytes of the leaf object and its numbers. The caller sets
# both to 0 before the leaf works and hands them to the budget afterwards; nothing is measured around a record.
_G = [0, 0]
PARTS_CHECK = os.environ.get('BME_PARTS_CHECK') == '1'   # test mode: also measure before and after, as build v2; must agree
PARTS_STATS = [0, 0]                                     # leaf events checked, events where the two disagree
if PARTS_CHECK:
    import atexit as _atexit
    _atexit.register(lambda: print('PARTSCHECK,checked=%d,different=%d' % tuple(PARTS_STATS), flush=True))


def nbytes(v) -> int:
    """Bytes of a number as an object of its own: nothing for None, booleans and Python's shared small integers."""
    if v is None or v is True or v is False:
        return 0
    if type(v) is int and -5 <= v <= 256:
        return 0
    return _getsizeof(v)


class Shape:
    """A kind pattern (one kind per slot) with what follows from it: offsets, row width, the empty class row.
    Shared by every layout with that pattern, and gone with the last of them (weak table): an ARF with mixed
    features makes hundreds of patterns over a stream, and keeping them all was 0.34 MB counted for nothing."""

    __slots__ = ("kinds", "off", "width", "row", "doff", "dn", "nsp", "compact", "nnum", "__weakref__")


_SHAPES = weakref.WeakValueDictionary()   # kind pattern -> Shape


def _piece(kind) -> array:
    """The part of a class row for one slot: kind 0 numeric, -1 nominal with a value list, V > 0 nominal with V places."""
    if kind == 0:
        return _NUM
    if kind < 0:
        return _NOM
    return _NOM + array("d", [0.0] * kind)


def _shape(kinds: tuple, compact: bool = False) -> Shape:
    """compact = the MOA block: a class row is [class weight | mean, S, min, max per numeric feature | one count per
    declared value]. The weight is kept ONCE per row (every record brings every feature of the leaf, so each feature
    would hold the same number); a nominal feature that learns its values as they arrive needs no cell at all."""
    if compact:
        key = (kinds, True)
        sh = _SHAPES.get(key)
        if sh is None:
            off, doff, w, dn, nsp = [0] * len(kinds), [], 1, 0, 0
            for s, kd in enumerate(kinds):
                if kd == 0:
                    off[s] = w
                    w += 4
            nnum = (w - 1) // 4
            for s, kd in enumerate(kinds):
                if kd > 0:
                    off[s] = w
                    w += kd
                    doff.append(dn)
                    dn += kd
                else:
                    doff.append(-1)
                    nsp += kd < 0
            sh = Shape()
            sh.kinds, sh.off, sh.width, sh.doff, sh.dn, sh.nsp, sh.compact, sh.nnum = kinds, tuple(off), w, tuple(doff), dn, nsp, True, nnum
            sh.row = array("d", [0.0] + [0.0, 0.0, INF, -INF] * nnum + [0.0] * dn)
            _SHAPES[key] = sh
        return sh
    sh = _SHAPES.get(kinds)
    if sh is None:
        off, doff, w, dn, nsp, row = [], [], 0, 0, 0, array("d")
        for kd in kinds:
            off.append(w)
            piece = _piece(kd)
            w += len(piece)
            row = row + piece
            if kd > 0:
                doff.append(dn)
                dn += kd
            else:
                doff.append(-1)
                nsp += kd < 0
        sh = Shape()
        sh.kinds, sh.off, sh.width, sh.row, sh.doff, sh.dn, sh.nsp = kinds, tuple(off), w, row, tuple(doff), dn, nsp
        sh.compact, sh.nnum = False, sum(1 for kd in kinds if kd == 0)
        _SHAPES[kinds] = sh
    return sh


def shape_bytes(sh: Shape) -> int:
    return (_getsizeof(sh) + _getsizeof(sh.kinds) + _getsizeof(sh.off) + _getsizeof(sh.row) + _getsizeof(sh.doff)
            + sum(nbytes(i) for i in sh.off) + sum(nbytes(i) for i in sh.doff) + sum(nbytes(i) for i in sh.kinds)
            + nbytes(sh.width) + nbytes(sh.dn) + nbytes(sh.nsp) + nbytes(sh.nnum))


class Layout:
    """Feature slots of a leaf: names in the order the leaf met them, kind, offset inside a class row.

    Leaves with the same features share one Layout; it is dropped when its last leaf goes (weak table in Schema).
    Small layouts (ARF's random subsets) carry no dictionary: the slot is found by a scan of the names.
    """

    __slots__ = ("names", "shape", "nom", "off", "width", "row", "doff", "dn", "nsp", "pos", "compact", "nnum", "idx", "full", "__weakref__")

    def __init__(self, names: tuple, nom: tuple, compact: bool = False, idx=None, full: bool = False):
        self.names = names
        # nom[s]: 0 numeric, -1 nominal with a value list, V > 0 nominal with V declared values at fixed places
        sh = self.shape = _shape(nom, compact)       # held here: the pattern lives as long as one layout uses it
        self.nom, self.off, self.width, self.row, self.doff, self.dn, self.nsp = sh.kinds, sh.off, sh.width, sh.row, sh.doff, sh.dn, sh.nsp
        self.compact, self.nnum = compact, sh.nnum
        # positions of the leaf's features in the record, when the schema offers the order of the features:
        # full = the leaf holds every feature in the record's own order (bagging, single tree); idx = a subset (ARF)
        self.idx, self.full = idx, full
        # a compact layout finds nothing by name on the usual path, so it keeps no name dictionary
        self.pos = {n: i for i, n in enumerate(names)} if len(names) > 8 and not compact else None

    def own_bytes(self) -> int:
        """What this layout adds: itself, its names tuple, its dictionary, its entry in the schema's table."""
        b = _getsizeof(self) + _getsizeof(self.names) + 152     # 152: key tuple (64) and weak reference (88) in the table
        if self.pos is not None:
            b += _getsizeof(self.pos) + sum(nbytes(i) for i in self.pos.values())
        if self.idx is not None:
            b += _getsizeof(self.idx) + sum(nbytes(i) for i in self.idx)
        return b


EMPTY = Layout((), ())


class Schema:
    """What the leaves of one tree (or one forest) share: layouts, canonical objects, integer codes of nominal values.

    With a Budget (self.bud) every growth of these tables is counted when it happens, measured before and after.
    """

    def __init__(self):
        self.code: dict = {}       # nominal value -> integer code
        self.vals: list = []       # integer code -> the canonical value object
        self.objs: dict = {}       # label or feature name -> the canonical object
        self.tups: dict = {}       # label tuple -> the canonical tuple
        self.shapes: dict = {}     # kind pattern in use -> [layouts using it, bytes counted for it]
        self.domain: dict = {}     # nominal feature -> its DECLARED values, when a schema is available (ARFF header)
        self.dindex: dict = {}     # nominal feature -> {value: position among the declared values}
        self.dsets: dict = {}      # declared value list -> (the list, its position dictionary): shared by features
                                   # that declare the same values (499 yes/no features keep ONE list, not 499)
        self.layouts = weakref.WeakValueDictionary()
        self.bud = None
        # offered by the caller when it knows them (a file header): the order of the features in every record
        self.order = None          # tuple of feature names, or None: nothing is assumed
        self.index = None          # feature name -> position
        self.npos = ()             # (position, {value: place}) of the nominal features with declared values at fixed places

    def offer_order(self, names):
        """The records will bring exactly these features in this order (a file header says so). Used only to reach a
        leaf's values by position; a record that does not match is handled by name, as without this call."""
        bud = self.bud
        b0 = self.order_bytes() if bud is not None else 0
        self.order = tuple(self.canon(n) for n in names)
        self.index = {n: i for i, n in enumerate(self.order)}
        self._set_npos()
        if bud is not None:
            bud.grow("schema", self.order_bytes() - b0)

    def _set_npos(self):
        if self.index is None:
            return
        self.npos = tuple((self.index[n], ix) for n, ix in self.dindex.items() if n in self.index and 0 < len(ix) <= DENSE)

    def order_bytes(self) -> int:
        if self.order is None:
            return 0
        b = _getsizeof(self.order) + _getsizeof(self.index) + sum(nbytes(i) for i in self.index.values()) + _getsizeof(self.npos)
        for p, _ in self.npos:
            b += 56 + nbytes(p)
        return b

    def table_bytes(self) -> int:
        return (_getsizeof(self.code) + _getsizeof(self.vals) + _getsizeof(self.objs) + _getsizeof(self.tups)
                + _getsizeof(self.shapes))

    def declare(self, name, values):
        """The values of a nominal feature are known in advance (a file header gave them)."""
        bud = self.bud
        b0 = self.domain_bytes() if bud is not None else 0
        name = self.canon(name)
        key = tuple(values)
        pair = self.dsets.get(key)
        if pair is None:
            pair = self.dsets[key] = (key, {v: i for i, v in enumerate(key)})
        self.domain[name], self.dindex[name] = pair
        b1 = self.order_bytes() if bud is not None else 0
        self._set_npos()
        if bud is not None:
            bud.grow("schema", self.domain_bytes() - b0 + self.order_bytes() - b1)

    def domain_bytes(self) -> int:
        b = _getsizeof(self.domain) + _getsizeof(self.dindex) + _getsizeof(self.dsets)
        for vals, pair in self.dsets.items():
            ix = pair[1]
            b += (_getsizeof(pair) + _getsizeof(vals) + sum(_getsizeof(v) for v in vals) + _getsizeof(ix)
                  + sum(nbytes(i) for i in ix.values()))
        return b

    def kind(self, name, v, nomattr) -> int:
        """River's rule for "nominal" (declared as such by the user, or a first value that is not a number), then:
        V declared values, at most DENSE -> V; any other nominal feature -> -1; numeric -> 0."""
        if (nomattr is not None and name in nomattr) or not isinstance(v, numbers.Number):
            d = self.domain.get(name)
            return len(d) if d is not None and 0 < len(d) <= DENSE else -1
        return 0

    def extend(self, lay: Layout, name, kind: int) -> Layout:
        return self.layout(lay.names + (name,), lay.nom + (kind,))

    def layout(self, names: tuple, kinds: tuple, compact: bool = False) -> Layout:
        """The layout for these feature names and kinds, made in one step (names must be canonical objects)."""
        new = self.layouts.get((names, kinds, compact))
        if new is None:
            bud = self.bud
            idx, full = None, False
            if compact and self.index is not None:
                try:
                    idx = tuple(self.index[n] for n in names)
                except KeyError:
                    idx = None
                if idx is not None and len(idx) == len(self.order) and idx == tuple(range(len(idx))):
                    idx, full = None, True
            new = Layout(names, kinds, compact, idx, full)
            nom = (new.nom, True) if compact else new.nom
            use = self.shapes.get(nom)
            if use is None:           # a kind pattern new to this schema: counted while a layout uses it
                b0 = _getsizeof(self.shapes)
                use = self.shapes[nom] = [0, 0]
                # the pattern, this list and its two numbers. The table itself is counted apart, at its real size:
                # a Python dictionary does not shrink when a key is deleted, and CAN shrink at a later insert
                # (booked inside a pattern, that negative step put the count 36,848 B under the schema: smoke test)
                use[1] = shape_bytes(new.shape) + 72 + 28 + 28 + (56 if compact else 0)   # 56: the key (pattern, True) of a compact pattern
                if bud is not None:
                    bud.grow("schema", use[1])
                    d = _getsizeof(self.shapes) - b0
                    if d > 0:
                        bud.grow("schema", d)
                    elif d:
                        bud.give_back("schema", -d)
            use[0] += 1
            data = self.layouts.data
            b0 = _getsizeof(data)
            self.layouts[(new.names, new.nom, compact)] = new
            b = new.own_bytes()
            if bud is not None:
                bud.grow("schema", b)
                d = _getsizeof(data) - b0                          # the table's own dictionary can grow, or shrink
                if d > 0:
                    bud.grow("schema", d)
                elif d:
                    bud.give_back("schema", -d)
            # counted while it lives; given back when its last leaf lets it go, and its pattern with the last layout
            weakref.finalize(new, self._layout_gone, nom, b)
        return new

    def _layout_gone(self, nom, b):
        use = self.shapes[nom]
        use[0] -= 1
        if use[0] == 0:
            del self.shapes[nom]
            b += use[1]
        if self.bud is not None:
            self.bud.give_back("schema", b)

    def encode(self, v) -> int:
        c = self.code.get(v)
        if c is None:
            bud = self.bud
            if bud is None:
                c = self.code[v] = len(self.vals)
                self.vals.append(v)
            else:
                b0 = _getsizeof(self.code) + _getsizeof(self.vals)
                c = self.code[v] = len(self.vals)
                self.vals.append(v)
                bud.grow("schema", _getsizeof(self.code) + _getsizeof(self.vals) - b0 + _getsizeof(v) + nbytes(c))
        return c

    def value(self, v):
        return self.vals[self.encode(v)]

    def canon(self, o):
        """The one object kept for a label or a feature name."""
        c = self.objs.get(o)
        if c is None:
            bud = self.bud
            if bud is None:
                self.objs[o] = c = o
            else:
                b0 = _getsizeof(self.objs)
                self.objs[o] = c = o
                bud.grow("schema", _getsizeof(self.objs) - b0 + _getsizeof(o))
        return c

    def labels(self, t: tuple) -> tuple:
        c = self.tups.get(t)
        if c is None:
            bud = self.bud
            if bud is None:
                self.tups[t] = c = t
            else:
                b0 = _getsizeof(self.tups)
                self.tups[t] = c = t
                bud.grow("schema", _getsizeof(self.tups) - b0 + _getsizeof(t))
        return c


_SCHEMAS: dict = {}


def schema_for(key) -> Schema:
    if key is None:
        return Schema()
    s = _SCHEMAS.get(key)
    if s is None:
        s = _SCHEMAS[key] = Schema()
    return s


# The record being handled now, read ONCE for the whole ensemble when the schema offers the order of the features:
# [record, schema, its values as a list in that order (None: no order offered, or the record does not match it, or it
# holds a missing value), the place of each declared nominal value]. Module level: not part of any model.
_REC = [None, None, None, None]


def _record(x, sch):
    if x is _REC[0] and sch is _REC[1]:
        return
    vals = codes = None
    order = sch.order
    if order is not None and len(x) == len(order) and tuple(x) == order:
        vals = list(x.values())
        if None in vals:
            vals = None
        else:
            npos = sch.npos
            if npos:
                codes = vals[:]
                for p, ix in npos:
                    codes[p] = ix.get(vals[p])
    _REC[0], _REC[1], _REC[2], _REC[3] = x, sch, vals, codes


_CODES = [None]     # places of the declared nominal values of the leaf's features, set by _gather with its result


class BlockLeaf(LeafMajorityClass):
    """Leaf predicting the majority class; class counts in a list, statistics in arrays. Base of the Naive Bayes leaves."""

    def __init__(self, stats, depth, sch):
        # HTLeaf.__init__ is not called on purpose: no dictionaries, no set of disabled attributes.
        # Every field is set here, in the same order for every leaf: a field added later to some leaves only makes
        # Python give each of those leaves a private attribute dictionary (several hundred bytes).
        self.sl = sch.labels(tuple(sch.canon(c) for c in stats))
        self.sw = list(stats.values())
        self.depth = depth
        self.lay = EMPTY      # None = holds no statistics (frozen by the budget, or deactivated by River)
        self.fx = None
        self.nk = None
        self.na = None
        self.nc = None
        self.da = None        # arrival order of the declared values, per feature with fixed places
        self.cl = ()          # class labels in the local order of the statistics
        self.dv = None        # slot -> class order, only where it differs from "present classes by local index"
        self._last_split_attempt_at = self.total_weight
        self.fz = None        # bytes released when the budget froze this leaf (None = not frozen by the budget)
        self._rs = 0          # bytes still reserved for a woken leaf (idea 1: a leaf is woken at its full block)
        self._wk = None       # weight seen when the leaf was woken (protection for one grace period)
        self.feature_indices = ()   # used by ARF's leaves only

    # ---- class counts: stock's dictionary, kept as two sequences
    @property
    def stats(self):
        return dict(zip(self.sl, self.sw))

    @property
    def total_weight(self):
        sw = self.sw
        return sum(sw) if sw else 0

    def update_stats(self, y, w):
        raise NotImplementedError("the block leaf counts classes with _count")

    def _count(self, y, w, sch):
        try:
            self.sw[self.sl.index(y)] += w
        except ValueError:
            self.sl = sch.labels(self.sl + (sch.canon(y),))
            self.sw.append(w)

    def _count_b(self, y, w, sch) -> int:
        """_count, returning the bytes the weights list gained (its own growth and number objects that became larger)."""
        sw = self.sw
        try:
            i = self.sl.index(y)
        except ValueError:
            b0 = _getsizeof(sw)
            self.sl = sch.labels(self.sl + (sch.canon(y),))
            sw.append(w)
            return _getsizeof(sw) - b0 + nbytes(w)
        old = sw[i]
        new = old + w
        sw[i] = new
        if type(new) is float:
            return 0 if type(old) is float else 24 - nbytes(old)
        return nbytes(new) - nbytes(old)

    def calculate_promise(self):
        sw = self.sw
        total_seen = sum(sw)
        if total_seen > 0:
            return total_seen - max(sw)
        return 0

    def observed_class_distribution_is_pure(self):
        count = 0
        for weight in self.sw:
            if weight != 0:
                count += 1
                if count == 2:
                    break
        return count < 2

    def _mc(self):
        """River's normalize_values_in_dict(stats, inplace=False): every weight times (1 / sum)."""
        sw = self.sw
        factor = sum(sw)
        if factor == 0 or math.isnan(factor):
            return dict(zip(self.sl, sw))
        m = 1 / factor
        return {label: v * m for label, v in zip(self.sl, sw)}

    def __repr__(self):
        return LeafMajorityClass.__repr__(self)

    # ---- bytes of the leaf, in the three parts the budget counts
    def _abytes(self) -> int:
        """Arrays and tuples of the statistics, by the exact formula (80 + 8 per item; tuple 40 + 8 per item)."""
        b = 0
        a = self.fx
        if a is not None:
            b += 80 + 8 * len(a)
        a = self.nk
        if a is not None:
            b += 240 + 16 * len(a) + 8 * len(self.nc)       # nk, na, nc
        a = self.da
        if a is not None:
            b += 80 + len(a)
        a = self.cl
        if a:
            b += 40 + 8 * len(a)
        a = self.dv
        if a is not None:
            b += _getsizeof(a) + sum(40 + 8 * len(t) + nbytes(s) for s, t in a.items())
        return b

    def _cbytes(self) -> int:
        """The weights list and the number objects in it (the labels tuple belongs to the schema)."""
        sw = self.sw
        b = _getsizeof(sw)
        for v in sw:
            b += nbytes(v)
        return b

    def _obytes(self) -> int:
        """The leaf object and the numbers it holds; the weight at the last split check, which River sets itself
        after the leaf has learned, is always counted at 32 B."""
        b = _getsizeof(self) + 32 + nbytes(self.fz) + nbytes(self._rs) + nbytes(self._wk) + nbytes(self.depth)
        fi = self.feature_indices
        if fi:
            b += 40 + 8 * len(fi)
        return b

    def _parts(self):
        return self._abytes(), self._cbytes(), self._obytes()

    # ---- River's leaf interface
    def is_active(self):
        return self.lay is not None

    def activate(self):
        if self.lay is None:
            self.lay = EMPTY

    def deactivate(self):
        self.lay = None
        self.fx = self.nk = self.na = self.nc = self.da = self.dv = None
        self.cl = ()

    def disable_attribute(self, att_id):
        raise NotImplementedError("remove_poor_attrs is not supported by the block leaf")

    def learn_one(self, x, y, *, w=1.0, tree=None):
        bud = tree._budget
        if bud is None:
            self._count(y, w, tree._schema)
            if self.lay is not None:
                self._learn(x, y, w, tree)
            return
        p0 = self._parts() if PARTS_CHECK else None
        _G[0] = _G[1] = 0
        dc = self._count_b(y, w, tree._schema)
        if self.lay is not None and bud.admit(self, x, y, tree):   # asked BEFORE the statistics may grow
            self._learn(x, y, w, tree)
        if PARTS_CHECK:
            self._parts_check(p0, dc)
        bud.leaf_delta(self, _G[0], dc, _G[1])

    def _parts_check(self, p0, dc):
        p1 = self._parts()
        rs_obj = 0      # the reservation's own number changes inside the budget (grew), after this check
        PARTS_STATS[0] += 1
        if (p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2] - rs_obj) != (_G[0], dc, _G[1]):
            PARTS_STATS[1] += 1
            if PARTS_STATS[1] <= 5:
                print('PARTSDIFF measured', (p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]), 'noted', (_G[0], dc, _G[1]), type(self).__name__, flush=True)

    def prediction(self, x, *, tree=None):
        return self._mc()

    def _nb_counted(self, x, tree):
        """Naive Bayes; a query can make a class known to the statistics (one more row): counted, then room is made."""
        bud = tree._budget
        if bud is None:
            return self._nb(x, tree)
        a0 = self._abytes() if PARTS_CHECK else 0
        _G[0] = _G[1] = 0
        r = self._nb(x, tree)
        d = _G[0]
        if PARTS_CHECK:
            PARTS_STATS[0] += 1
            if self._abytes() - a0 != d:
                PARTS_STATS[1] += 1
                if PARTS_STATS[1] <= 5:
                    print('PARTSDIFF query measured', self._abytes() - a0, 'noted', d, flush=True)
        if d:
            bud.leaf_delta(self, d, 0, 0)
            bud.settle(self)
        return r

    # ---- storage
    def _features(self, x, tree):
        return x.items()

    def _class(self, y, sch) -> int:
        cl = self.cl
        try:
            return cl.index(y)
        except ValueError:
            pass
        k = len(cl)
        self.cl = cl + (sch.canon(y),)
        g = 8 if k else 48                  # the class tuple: 40 + 8 per item, counted only when it is not empty
        lay = self.lay
        if lay.width:
            if self.fx is None:
                self.fx = lay.row + array("d")
                g += 80 + 8 * lay.width
            else:
                self.fx = self.fx + lay.row
                g += 8 * lay.width
        nc = self.nc
        if nc is not None:      # one more column in every entry row
            new = []
            for p in range(len(self.nk)):
                new.extend(nc[p * k:(p + 1) * k])
                new.append(0.0)
            self.nc = array("d", new)
            g += 8 * len(self.nk)
        _G[0] += g
        return k

    def _add_slot(self, sch: Schema, name, kind: int) -> Layout:
        a0 = self._abytes()           # a rare event (a feature the leaf had not met): measured around the event itself
        try:
            return self._add_slot_(sch, name, kind)
        finally:
            _G[0] += self._abytes() - a0

    def _add_slot_(self, sch: Schema, name, kind: int) -> Layout:
        old = self.lay
        lay = self.lay = sch.extend(old, sch.canon(name), kind)
        if kind > 0:
            self.da = (array("B") if self.da is None else self.da) + array("B", [255] * kind)
        c = len(self.cl)
        if c:
            add = _piece(kind)
            w = old.width
            fx = self.fx
            new = array("d")
            for k in range(c):
                new = new + fx[k * w:(k + 1) * w] + add if w else new + add
            self.fx = new
        return lay

    def _present(self, s: int, k: int, lay: Layout) -> bool:
        i = k * lay.width + lay.off[s]
        fx = self.fx
        if lay.compact:      # a nominal feature knows a class as soon as the class has a row
            return True if lay.nom[s] else fx[i + 2] <= fx[i + 3]
        return fx[i] >= 0.0 if lay.nom[s] else fx[i + 3] <= fx[i + 4]

    def _gather(self, x, sch, lay):
        """The values of this leaf's features in the order of its slots, or None when the record does not bring every
        one of them (or brings a feature the leaf does not hold). By position when the schema offers the order."""
        _record(x, sch)
        rec = _REC[2]
        if rec is not None:
            if lay.full:
                _CODES[0] = _REC[3]
                return rec
            idx = lay.idx
            # a subset by position only for a leaf that watches a fixed subset (ARF); a leaf that watches every feature
            # and holds fewer than the record brings has met a new feature: handled below
            if idx is not None and self.feature_indices:
                if lay.dn:
                    c0 = _REC[3]
                    _CODES[0] = [c0[i] for i in idx]
                return [rec[i] for i in idx]
        _CODES[0] = None
        names = lay.names
        if not self.feature_indices and len(x) != len(names):
            return None
        try:
            vals = [x[a] for a in names]
        except KeyError:
            return None
        return None if None in vals else vals

    def _to_own(self, tree, lay, ask: bool) -> bool:
        """This leaf leaves the compact row: a record did not bring every feature. From now on every feature keeps its
        own weight (the row of build v2), as the MOA block does from a leaf's first missing value."""
        sch = tree._schema
        c = len(self.cl)
        m = len(lay.names)
        nom = lay.nom
        w2 = sum(5 if kd == 0 else 1 if kd < 0 else 1 + kd for kd in nom)
        g = 8 * (w2 - lay.width) * c if self.fx is not None else 0
        bud = tree._budget
        if ask and bud is not None:
            need = g + 640 + 232 * m + 8 * w2          # the rows, and a layout and kind pattern that may be new
            if not bud._fits(need, self._rs, self):
                bud.stat["postponed"] += 1
                return False
        new = sch.layout(lay.names, nom)
        if self.fx is not None:
            old, wd, off = self.fx, lay.width, lay.off
            cells = []
            for k in range(c):
                b = k * wd
                wt = old[b]
                for s, kd in enumerate(nom):
                    o = b + off[s]
                    if kd == 0:
                        cells += [wt if old[o + 2] <= old[o + 3] else 0.0, old[o], old[o + 1], old[o + 2], old[o + 3]]
                    elif kd > 0:
                        cells.append(wt)
                        cells += old[o:o + kd].tolist()
                    else:
                        cells.append(wt)
            self.fx = array("d", cells)
            _G[0] += g
        self.lay = new
        return True

    def _arrive(self, s: int, k: int, lay: Layout):
        """Class k is about to become present for slot s: keep the slot's own class order when it stops being 0..C-1."""
        dv = self.dv
        if dv is not None and s in dv:
            dv[s] = dv[s] + (k,)
            _G[0] += 8
            return
        c = len(self.cl)
        for k2 in range(k + 1, c):
            if self._present(s, k2, lay):
                order = tuple(j for j in range(c) if j != k and self._present(s, j, lay)) + (k,)
                if dv is None:
                    dv = self.dv = {}
                    b0 = 0
                else:
                    b0 = _getsizeof(dv)
                dv[s] = order
                _G[0] += _getsizeof(dv) - b0 + 40 + 8 * len(order) + nbytes(s)
                return

    def _order(self, s: int, lay: Layout) -> tuple:
        dv = self.dv
        if dv is not None and s in dv:
            return dv[s]
        return tuple(k for k in range(len(self.cl)) if self._present(s, k, lay))

    def _learn(self, x, y, w, tree):
        lay = self.lay
        if lay.compact:
            return self._learn_c(x, y, w, tree, lay)
        sch = tree._schema
        nomattr = tree.nominal_attributes
        k = -1
        feats = self._features(x, tree)
        first = lay is EMPTY
        if first:
            # the leaf's first record: its layout is made in ONE step from all the features of the record (building it
            # slot by slot made one layout and one kind pattern per feature: 499 of each on a 499-feature stream)
            feats = list(feats)
            if not feats:
                return
            names = tuple(sch.canon(a) for a, _ in feats)
            # compact (the MOA block) when this record brings every feature of the leaf with a value
            fi = self.feature_indices
            compact = COMPACT and (len(feats) == len(fi) if fi else True) and all(v is not None for _, v in feats)
            lay = self.lay = sch.layout(names, tuple(sch.kind(a, v, nomattr) for a, (_, v) in zip(names, feats)), compact)
            if lay.dn:
                self.da = array("B", [255] * lay.dn)
                _G[0] += 80 + lay.dn
            if compact:
                return self._learn_c(x, y, w, tree, lay)
        if not first and LEARN_ARRAY_MIN <= len(lay.names) == len(x) and not lay.dn and not lay.nsp and type(feats) is _ITEMS:
            if self._learn_array(x, y, w, lay, sch, feats):
                return
        if not first and LEARN_ROWS and not lay.dn and not lay.nsp:      # the row update loses on nominal slots (measured)
            feats = list(feats)
            if self._learn_rows(feats, y, w, lay, sch):
                return
        s = -1
        for att_id, v in feats:
            if first:
                s += 1
            else:
                pos = lay.pos
                if pos is not None:
                    s = pos.get(att_id)
                else:
                    try:
                        s = lay.names.index(att_id)
                    except ValueError:
                        s = None
                if s is None:
                    lay = self._add_slot(sch, att_id, sch.kind(sch.canon(att_id), v, nomattr))
                    s = len(lay.names) - 1
            if v is None:
                continue
            if k < 0:
                k = self._class(y, sch)
            fx = self.fx
            i = k * lay.width + lay.off[s]
            if lay.nom[s]:
                if fx[i] < 0.0:
                    self._arrive(s, k, lay)
                    fx[i] = 0.0
                fx[i] += w
                kd = lay.nom[s]
                if kd > 0:                         # declared values: the count is at a fixed place, found by index
                    idx = sch.dindex[lay.names[s]].get(v)
                    if idx is None:
                        raise ValueError(f"value {v!r} is not among the declared values of feature {lay.names[s]!r}")
                    j = i + 1 + idx
                    if fx[j] == 0.0:               # perhaps the first time this value arrives at the leaf: keep the order
                        da = self.da
                        q = lay.doff[s]
                        for q in range(q, q + kd):
                            e = da[q]
                            if e == idx:
                                break
                            if e == 255:
                                da[q] = idx
                                break
                    fx[j] += w
                    continue
                key = (s << 40) | sch.encode(v)
                nk = self.nk
                c = len(self.cl)
                if nk is None:
                    self.nk = array("q", [key])
                    self.na = array("q", [0])
                    self.nc = array("d", [0.0] * c)
                    p = 0
                    _G[0] += 256 + 8 * c                  # three arrays (240) and the first entry (16 + 8 per class)
                else:
                    p = bisect_left(nk, key)
                    if p == len(nk) or nk[p] != key:      # a value new to this feature at this leaf
                        self.na = self.na[:p] + array("q", [len(nk)]) + self.na[p:]     # its arrival rank
                        self.nk = nk[:p] + array("q", [key]) + nk[p:]
                        nc = self.nc
                        self.nc = nc[:p * c] + array("d", [0.0] * c) + nc[p * c:]
                        _G[0] += 16 + 8 * c
                self.nc[p * c + k] += w
            else:
                if fx[i + 3] <= fx[i + 4]:
                    if v < fx[i + 3]:
                        fx[i + 3] = v
                    if v > fx[i + 4]:
                        fx[i + 4] = v
                else:
                    self._arrive(s, k, lay)
                    fx[i + 3] = v
                    fx[i + 4] = v
                n = fx[i] + w                      # River's Mean.update and Var.update, same operations
                fx[i] = n
                old = fx[i + 1]
                m = old + w / n * (v - old)
                fx[i + 1] = m
                fx[i + 2] += w * (v - old) * (v - m)

    def _learn_c(self, x, y, w, tree, lay):
        """The update on the compact row: the class weight once, then every feature by its slot, values by position.
        The same operations in the same order as _learn (River's Mean.update and Var.update)."""
        sch = tree._schema
        vals = self._gather(x, sch, lay)
        if vals is None:
            if self._to_own(tree, lay, True):
                self._learn(x, y, w, tree)
            return
        cl = self.cl
        try:
            k = cl.index(y)
        except ValueError:
            k = self._class(y, sch)
        fx = self.fx
        b = k * lay.width
        n = fx[b] + w
        fx[b] = n
        nom = lay.nom
        if lay.nnum == len(nom):                   # every slot numeric: the cells follow each other, no kind to test
            i = b + 1
            for v in vals:
                mn = fx[i + 2]
                if mn <= fx[i + 3]:
                    if v < mn:
                        fx[i + 2] = v
                    if v > fx[i + 3]:
                        fx[i + 3] = v
                else:
                    self._arrive((i - b - 1) >> 2, k, lay)
                    fx[i + 2] = v
                    fx[i + 3] = v
                old = fx[i]
                m = old + w / n * (v - old)
                fx[i] = m
                fx[i + 1] += w * (v - old) * (v - m)
                i += 4
            return
        off = lay.off
        codes = _CODES[0]
        s = -1
        for v in vals:
            s += 1
            kd = nom[s]
            i = b + off[s]
            if kd == 0:
                mn = fx[i + 2]
                if mn <= fx[i + 3]:
                    if v < mn:
                        fx[i + 2] = v
                    if v > fx[i + 3]:
                        fx[i + 3] = v
                else:
                    self._arrive(s, k, lay)
                    fx[i + 2] = v
                    fx[i + 3] = v
                old = fx[i]
                m = old + w / n * (v - old)
                fx[i] = m
                fx[i + 1] += w * (v - old) * (v - m)
            elif kd > 0:                           # declared values: the count is at a fixed place, found by index
                idx = codes[s] if codes is not None else sch.dindex[lay.names[s]].get(v)
                if idx is None:
                    raise ValueError(f"value {v!r} is not among the declared values of feature {lay.names[s]!r}")
                j = i + idx
                if fx[j] == 0.0:                   # perhaps the first time this value arrives at the leaf: keep the order
                    da = self.da
                    q = lay.doff[s]
                    for q in range(q, q + kd):
                        e = da[q]
                        if e == idx:
                            break
                        if e == 255:
                            da[q] = idx
                            break
                fx[j] += w
            else:                                  # values learned as they arrive; the class total is the row's weight
                key = (s << 40) | sch.encode(v)
                nk = self.nk
                c = len(self.cl)
                if nk is None:
                    self.nk = array("q", [key])
                    self.na = array("q", [0])
                    self.nc = array("d", [0.0] * c)
                    p = 0
                    _G[0] += 256 + 8 * c
                else:
                    p = bisect_left(nk, key)
                    if p == len(nk) or nk[p] != key:
                        self.na = self.na[:p] + array("q", [len(nk)]) + self.na[p:]
                        self.nk = nk[:p] + array("q", [key]) + nk[p:]
                        nc = self.nc
                        self.nc = nc[:p * c] + array("d", [0.0] * c) + nc[p * c:]
                        _G[0] += 16 + 8 * c
                self.nc[p * c + k] += w

    def _learn_rows(self, feats, y, w, lay, sch) -> bool:
        """The record's class row is read once as a list, updated, and written back once. Same operations in the same
        order as the loop in _learn. Applies when every feature of the record already has a slot; else returns False
        with nothing changed."""
        pos = lay.pos
        names = lay.names
        slots = []
        try:
            if pos is not None:
                for att_id, v in feats:
                    slots.append(pos[att_id])
            else:
                for att_id, v in feats:
                    slots.append(names.index(att_id))
        except (KeyError, ValueError):
            return False
        k = -1
        row = None
        nom = lay.nom
        off = lay.off
        wd = lay.width
        for s, (att_id, v) in zip(slots, feats):
            if v is None:
                continue
            if k < 0:
                k = self._class(y, sch)
                b = k * wd
                row = self.fx[b:b + wd].tolist()
            o = off[s]
            kd = nom[s]
            if kd:
                if row[o] < 0.0:
                    self._arrive(s, k, lay)
                    row[o] = 0.0
                row[o] += w
                if kd > 0:                         # declared values: the count is at a fixed place, found by index
                    idx = sch.dindex[names[s]].get(v)
                    if idx is None:
                        self.fx[b:b + wd] = array("d", row)
                        raise ValueError(f"value {v!r} is not among the declared values of feature {names[s]!r}")
                    j = o + 1 + idx
                    if row[j] == 0.0:              # perhaps the first time this value arrives at the leaf: keep the order
                        da = self.da
                        q = lay.doff[s]
                        for q in range(q, q + kd):
                            e = da[q]
                            if e == idx:
                                break
                            if e == 255:
                                da[q] = idx
                                break
                    row[j] += w
                    continue
                key = (s << 40) | sch.encode(v)
                nk = self.nk
                c = len(self.cl)
                if nk is None:
                    self.nk = array("q", [key])
                    self.na = array("q", [0])
                    self.nc = array("d", [0.0] * c)
                    p = 0
                    _G[0] += 256 + 8 * c                  # three arrays (240) and the first entry (16 + 8 per class)
                else:
                    p = bisect_left(nk, key)
                    if p == len(nk) or nk[p] != key:      # a value new to this feature at this leaf
                        self.na = self.na[:p] + array("q", [len(nk)]) + self.na[p:]     # its arrival rank
                        self.nk = nk[:p] + array("q", [key]) + nk[p:]
                        nc = self.nc
                        self.nc = nc[:p * c] + array("d", [0.0] * c) + nc[p * c:]
                        _G[0] += 16 + 8 * c
                self.nc[p * c + k] += w
            else:
                mn = row[o + 3]
                if mn <= row[o + 4]:
                    if v < mn:
                        row[o + 3] = v
                    if v > row[o + 4]:
                        row[o + 4] = v
                else:
                    self._arrive(s, k, lay)
                    row[o + 3] = v
                    row[o + 4] = v
                n = row[o] + w                     # River's Mean.update and Var.update, same operations
                row[o] = n
                old = row[o + 1]
                m = old + w / n * (v - old)
                row[o + 1] = m
                row[o + 2] += w * (v - old) * (v - m)
        if row is not None:
            self.fx[b:b + wd] = array("d", row)
        return True

    def _learn_array(self, x, y, w, lay, sch, feats) -> bool:
        """All features numeric, all present, the class already seen for every feature: one class row updated at once.

        The same operations in the same order as the scalar code (River's Mean.update and Var.update); every step is an
        exact IEEE operation. Returns False, having changed nothing but the class list, when the case does not apply.
        """
        if tuple(x) != lay.names:        # the record's features in the leaf's own order (feats is x.items(), not consumed)
            return False
        vals = list(x.values())
        try:
            xv = np.array(vals, dtype=np.float64)
        except (TypeError, ValueError):
            return False
        k = self._class(y, sch)
        wd = lay.width
        R = np.frombuffer(self.fx, dtype=np.float64, count=wd, offset=8 * k * wd).reshape(len(vals), 5)
        mn = R[:, 3]
        mx = R[:, 4]
        if not (mn <= mx).all():
            return False
        np.copyto(mn, xv, where=xv < mn)
        np.copyto(mx, xv, where=xv > mx)
        n = R[:, 0] + w
        R[:, 0] = n
        old = R[:, 1].copy()
        m = old + w / n * (xv - old)
        R[:, 1] = m
        R[:, 2] += w * (xv - old) * (xv - m)
        return True

    def _gauss(self, i: int) -> RsGaussian:
        fx = self.fx
        n = fx[i]
        return RsGaussian(ddof=1, n=n, mean=fx[i + 1], variance=fx[i + 2] / (n - 1) if n > 1 else 0.0)

    # ---- Naive Bayes, as tree.utils.do_naive_bayes_prediction
    def _nb(self, x, tree):
        if NB_CHECK and not (self.lay is not None and self.lay.compact):
            votes = self._nb_fast(x, tree)
            ref = self._nb_ref(x, tree)
            NB_STATS[0] += 1
            if list(votes.items()) != list(ref.items()):
                NB_STATS[2] += 1
            return votes
        return self._nb_fast(x, tree)

    def _nb_fast(self, x, tree):
        """Naive Bayes on the stored numbers. Same operations in the same order as _nb_ref; what differs is how the
        numbers are reached: a class row is read ONCE as a list (indexing the block builds a float object per number),
        the class's row is looked up once per class, and the log density of a numeric feature is River's own formula
        (rust_src/gaussian.rs, 0.27.0) instead of a River Gaussian object built per class and feature."""
        sw = self.sw
        total_weight = sum(sw)
        if not sw or total_weight == 0:
            return {}
        lay = self.lay
        if lay.compact:
            return self._nb_c(x, tree, lay, sw, total_weight)
        names = lay.names
        cl = self.cl
        fx = self.fx
        wd = lay.width
        log = math.log
        votes = {}
        if fx is not None and not lay.dn and not lay.nsp and len(x) == len(names) and tuple(x) == names:
            # every slot numeric (no declared values, no value lists: a nominal slot with 4 declared values is also 5 numbers wide)
            # and the record has exactly the leaf's features, in the leaf's order
            NB_STATS[3] += 1
            vals = list(x.values())
            for label, class_weight in zip(self.sl, sw):
                if class_weight > 0:
                    acc = log(class_weight / total_weight)
                else:
                    votes[label] = 0.0
                    continue
                if label in cl:
                    b = cl.index(label) * wd
                    row = fx[b:b + wd].tolist()
                    for n, mean, S, mn, mx, v in zip(row[0::5], row[1::5], row[2::5], row[3::5], row[4::5], vals):
                        if mn <= mx and n > 1:
                            d1 = n - 1.0
                            var = (d1 * (S / d1)) / d1
                            if var > 0.0:
                                d = v - mean
                                log_p = d * d / (-2.0 * var) - HALF_LOG_TAU - 0.5 * log(var)
                                if log_p > -INF:
                                    acc += log_p
                votes[label] = acc
        else:
            NB_STATS[1] += 1
            sch = tree._schema
            nom = lay.nom
            off = lay.off
            here = [(s, x[name]) for s, name in enumerate(names) if name in x]
            for label, class_weight in zip(self.sl, sw):
                if class_weight > 0:
                    acc = log(class_weight / total_weight)
                else:
                    votes[label] = 0.0
                    continue
                if label in self.cl:
                    k = self.cl.index(label)
                    row = self.fx[k * wd:(k + 1) * wd].tolist()
                else:
                    k = -1                # no row for this class yet; a nominal feature below makes one, as in stock
                    row = None
                for s, v in here:
                    kd = nom[s]
                    if kd:
                        if k < 0:
                            k = self._class(label, sch)
                            row = self.fx[k * wd:(k + 1) * wd].tolist()
                        o = off[s]
                        tot = row[o]
                        if tot < 0.0:
                            self._arrive(s, k, lay)
                            self.fx[k * wd + o] = 0.0
                            tot = row[o] = 0.0
                        if kd > 0:
                            idx = sch.dindex[names[s]].get(v)
                            if idx is None:
                                continue
                            cnt = row[o + 1 + idx]
                        else:
                            nk = self.nk
                            if nk is None or v is None or v not in sch.code:
                                continue
                            key = (s << 40) | sch.code[v]
                            p = bisect_left(nk, key)
                            if p == len(nk) or nk[p] != key:
                                continue
                            cnt = self.nc[p * len(self.cl) + k]
                        if cnt > 0 and tot > 0:
                            tmp = cnt / tot
                            if tmp > 0:
                                acc += log(tmp)
                    elif row is not None:
                        o = off[s]
                        if row[o + 3] <= row[o + 4]:
                            n = row[o]
                            if n > 1:
                                d1 = n - 1.0
                                var = (d1 * (row[o + 2] / d1)) / d1
                                if var > 0.0:
                                    d = v - row[o + 1]
                                    log_p = d * d / (-2.0 * var) - HALF_LOG_TAU - 0.5 * log(var)
                                    if log_p > -INF:
                                        acc += log_p
                votes[label] = acc
        max_ll = max(votes.values())
        lse = max_ll + log(sum(math.exp(lp - max_ll) for lp in votes.values()))
        for label in votes:
            votes[label] = math.exp(votes[label] - lse)
        return votes

    def _nb_c(self, x, tree, lay, sw, total_weight):
        """Naive Bayes on the compact row. The same operations in the same order as _nb_fast: the class weight stands
        where each feature's own weight stood (the same number while every record brings every feature)."""
        sch = tree._schema
        vals = self._gather(x, sch, lay)
        if vals is None:                 # a record without one of the leaf's features: the leaf keeps own weights from now on
            self._to_own(tree, lay, False)
            return self._nb_fast(x, tree)
        codes = _CODES[0]
        names = lay.names
        cl = self.cl
        fx = self.fx
        wd = lay.width
        nom = lay.nom
        off = lay.off
        log = math.log
        allnum = lay.nnum == len(nom)
        votes = {}
        for label, class_weight in zip(self.sl, sw):
            if class_weight > 0:
                acc = log(class_weight / total_weight)
            else:
                votes[label] = 0.0
                continue
            if label in cl:
                k = cl.index(label)
            elif allnum:
                votes[label] = acc
                continue
            else:                        # a nominal feature makes the class known to the statistics, as in stock
                k = self._class(label, sch)
                cl = self.cl
                fx = self.fx
            b = k * wd
            row = fx[b:b + wd].tolist()
            n = row[0]
            if allnum:
                if n > 1:
                    d1 = n - 1.0
                    for mean, S, mn, mx, v in zip(row[1::4], row[2::4], row[3::4], row[4::4], vals):
                        if mn <= mx:
                            var = (d1 * (S / d1)) / d1
                            if var > 0.0:
                                d = v - mean
                                log_p = d * d / (-2.0 * var) - HALF_LOG_TAU - 0.5 * log(var)
                                if log_p > -INF:
                                    acc += log_p
            else:
                s = -1
                for v in vals:
                    s += 1
                    kd = nom[s]
                    o = off[s]
                    if kd == 0:
                        if n > 1 and row[o + 2] <= row[o + 3]:
                            d1 = n - 1.0
                            var = (d1 * (row[o + 1] / d1)) / d1
                            if var > 0.0:
                                d = v - row[o]
                                log_p = d * d / (-2.0 * var) - HALF_LOG_TAU - 0.5 * log(var)
                                if log_p > -INF:
                                    acc += log_p
                        continue
                    if kd > 0:
                        idx = codes[s] if codes is not None else sch.dindex[names[s]].get(v)
                        if idx is None:
                            continue
                        cnt = row[o + idx]
                    else:
                        nk = self.nk
                        if nk is None or v not in sch.code:
                            continue
                        key = (s << 40) | sch.code[v]
                        p = bisect_left(nk, key)
                        if p == len(nk) or nk[p] != key:
                            continue
                        cnt = self.nc[p * len(self.cl) + k]
                    if cnt > 0 and n > 0:
                        tmp = cnt / n
                        if tmp > 0:
                            acc += log(tmp)
            votes[label] = acc
        max_ll = max(votes.values())
        lse = max_ll + log(sum(math.exp(lp - max_ll) for lp in votes.values()))
        for label in votes:
            votes[label] = math.exp(votes[label] - lse)
        return votes

    def _nb_ref(self, x, tree):
        """The frozen build's routine, unchanged: the reference of the test mode (BME_NB_CHECK=1)."""
        sw = self.sw
        total_weight = sum(sw)
        if not sw or total_weight == 0:
            return {}
        lay = self.lay
        sch = tree._schema
        here = [(s, x[name]) for s, name in enumerate(lay.names) if name in x]
        votes = {}
        for label, class_weight in zip(self.sl, sw):
            if class_weight > 0:
                votes[label] = math.log(class_weight / total_weight)
            else:
                votes[label] = 0.0
                continue
            for s, v in here:
                if lay.nom[s]:
                    # stock reads a defaultdict here, which makes the class known to the feature: same effect
                    k = self._class(label, sch)
                    fx = self.fx
                    i = k * lay.width + lay.off[s]
                    if fx[i] < 0.0:
                        self._arrive(s, k, lay)
                        fx[i] = 0.0
                    tot = fx[i]
                    kd = lay.nom[s]
                    if kd > 0:
                        idx = sch.dindex[lay.names[s]].get(v)
                        if idx is None:
                            continue
                        cnt = fx[i + 1 + idx]
                    else:
                        nk = self.nk
                        if nk is None or v is None or v not in sch.code:
                            continue
                        key = (s << 40) | sch.code[v]
                        p = bisect_left(nk, key)
                        if p == len(nk) or nk[p] != key:
                            continue
                        cnt = self.nc[p * len(self.cl) + k]
                    if cnt > 0 and tot > 0:
                        tmp = cnt / tot
                        if tmp > 0:
                            votes[label] += math.log(tmp)
                else:
                    try:
                        k = self.cl.index(label)
                    except ValueError:
                        continue
                    i = k * lay.width + lay.off[s]
                    fx = self.fx
                    if fx[i + 3] <= fx[i + 4]:
                        log_p = self._gauss(i).log_pdf(v)
                        if log_p > -INF:
                            votes[label] += log_p
        max_ll = max(votes.values())
        lse = max_ll + math.log(sum(math.exp(lp - max_ll) for lp in votes.values()))
        for label in votes:
            votes[label] = math.exp(votes[label] - lse)
        return votes

    def _nominal_suggestion(self, criterion, pre, s, att_id, lay, tree):
        best = BranchFactory()
        cl = self.cl
        c = len(cl)
        nk = self.nk
        nc = self.nc
        vals = tree._schema.vals
        w = lay.width
        o = lay.off[s]
        entries = []                      # (value, its counts per local class) in the order the values arrived
        kd = lay.nom[s]
        if kd > 0:
            dom = tree._schema.domain[att_id]
            da = self.da
            fx = self.fx
            d1 = 0 if lay.compact else 1      # the compact row keeps no class total in front of the counts
            q0 = lay.doff[s]
            for q in range(q0, q0 + kd):
                idx = da[q]
                if idx == 255:
                    break
                entries.append((dom[idx], [fx[k * w + o + d1 + idx] for k in range(c)]))
        elif nk is not None:
            lo = bisect_left(nk, s << 40)
            hi = bisect_left(nk, (s + 1) << 40)
            na = self.na
            for p in sorted(range(lo, hi), key=na.__getitem__):
                entries.append((vals[nk[p] & 0xFFFFFFFFFF], [nc[p * c + k] for k in range(c)]))
        order = self._order(s, lay)
        if not tree.binary_split:
            by_label = sorted(range(c), key=lambda k: cl[k])
            post = []
            for v, r in sorted(entries, key=lambda e: e[0]):
                post.append({cl[k]: r[k] for k in by_label if r[k] > 0})
            merit = criterion.merit_of_split(pre, post)
            best = BranchFactory(merit, att_id, sorted(v for v, _ in entries), post, numerical_feature=False, multiway_split=True)
        # one-against-the-rest splits. Stock rebuilds the "rest" by a loop over all values for every value; here it is
        # the class total minus the value's own count (the same number for whole-number weights).
        ot = 0 if lay.compact else o          # compact: the class total is the row's weight
        tot = [self.fx[k * w + ot] if c and self.fx is not None else 0.0 for k in range(c)]
        nval = [0] * c
        for _, r in entries:
            for k in range(c):
                if r[k] > 0:
                    nval[k] += 1
        row = {}
        seen = set()                      # the same set, filled in the same order, so ties break as in stock
        for v, r in entries:
            row[v] = r
            seen.add(v)
        for v in seen:
            r = row[v]
            equal = {}
            rest = {}
            for k in order:
                cnt = r[k]
                if cnt > 0:
                    equal[cl[k]] = cnt
                    if nval[k] > 1:
                        rest[cl[k]] = tot[k] - cnt
                elif nval[k] > 0:
                    rest[cl[k]] = tot[k]
            post = [equal, rest]
            merit = criterion.merit_of_split(pre, post)
            if best is None or merit > best.merit:
                best = BranchFactory(merit, att_id, v, post, numerical_feature=False, multiway_split=False)
        return best


    # ---- split candidates, as HTLeaf.best_split_suggestions with GaussianSplitter and NominalSplitterClassif
    def best_split_suggestions(self, criterion, tree):
        sw = self.sw
        maj_class = max(sw)
        if maj_class and maj_class / self.total_weight > tree.max_share_to_split:
            return [BranchFactory()]
        best = []
        pre = dict(zip(self.sl, sw))
        if tree.merit_preprune:
            best.append(BranchFactory())
        lay = self.lay
        for s, att_id in enumerate(lay.names):
            if lay.nom[s]:
                best.append(self._nominal_suggestion(criterion, pre, s, att_id, lay, tree))
            else:
                best.append(self._numeric_suggestion(criterion, pre, s, att_id, lay, tree.splitter.n_splits))
        return best

    def _numeric_suggestion(self, criterion, pre, s, att_id, lay, n_splits):
        best = BranchFactory()
        fx = self.fx
        cl = self.cl
        w = lay.width
        o = lay.off[s]
        order = self._order(s, lay)
        min_value = INF
        max_value = -INF
        if lay.compact:                       # (label, n, min, max, mean, S) of every class present for this feature
            cells = [(cl[k], fx[k * w], fx[k * w + o + 2], fx[k * w + o + 3], fx[k * w + o], fx[k * w + o + 1]) for k in order]
        else:
            cells = [(cl[k], fx[k * w + o], fx[k * w + o + 3], fx[k * w + o + 4], fx[k * w + o + 1], fx[k * w + o + 2]) for k in order]
        for _, _, mn, mx, _, _ in cells:
            if mn < min_value:
                min_value = mn
            if mx > max_value:
                max_value = mx
        if not min_value < INF:
            return best
        bin_size = max_value - min_value
        bin_size /= n_splits + 1.0
        est = [(label, n, mn, mx, RsGaussian(ddof=1, n=n, mean=mean, variance=S / (n - 1) if n > 1 else 0.0))
               for label, n, mn, mx, mean, S in cells]
        for j in range(n_splits):
            split_value = min_value + (bin_size * (j + 1))
            if not min_value < split_value < max_value:
                continue
            lhs = {}
            rhs = {}
            for label, n, mn, mx, g in est:
                if split_value < mn:
                    rhs[label] = n
                elif split_value >= mx:
                    lhs[label] = n
                else:
                    lhs[label] = g.cdf(split_value) * n
                    rhs[label] = n - lhs[label]
            post = [lhs, rhs]
            merit = criterion.merit_of_split(pre, post)
            if merit > best.merit:
                best = BranchFactory(merit, att_id, split_value, post)
        return best

class BlockLeafNB(BlockLeaf):
    def prediction(self, x, *, tree=None):
        if self.lay is not None and self.total_weight >= tree.nb_threshold:
            return self._nb_counted(x, tree)
        return self._mc()

    def disable_attribute(self, att_id):
        pass


class BlockLeafNBA(BlockLeaf):
    def __init__(self, stats, depth, sch):
        super().__init__(stats, depth, sch)
        self._mc_correct_weight = _ZERO
        self._nb_correct_weight = _ZERO

    def _obytes(self) -> int:
        b = BlockLeaf._obytes(self)
        v = self._mc_correct_weight
        if v is not _ZERO:
            b += nbytes(v)
        v = self._nb_correct_weight
        if v is not _ZERO:
            b += nbytes(v)
        return b

    def learn_one(self, x, y, *, w=1.0, tree=None):
        bud = tree._budget
        p0 = self._parts() if PARTS_CHECK and bud is not None else None
        _G[0] = _G[1] = 0
        if self.lay is not None:
            mc_pred = self._mc()
            if len(self.sw) == 0 or max(mc_pred, key=mc_pred.get) == y:
                if self._mc_correct_weight is _ZERO:
                    _G[1] += 24                    # the counter becomes a number of its own
                self._mc_correct_weight += w
            nb_pred = self._nb(x, tree)
            if len(nb_pred) > 0 and max(nb_pred, key=nb_pred.get) == y:
                if self._nb_correct_weight is _ZERO:
                    _G[1] += 24
                self._nb_correct_weight += w
        if bud is None:
            self._count(y, w, tree._schema)
            if self.lay is not None:
                self._learn(x, y, w, tree)
            return
        dc = self._count_b(y, w, tree._schema)
        if self.lay is not None and bud.admit(self, x, y, tree):
            self._learn(x, y, w, tree)
        if p0 is not None:
            self._parts_check(p0, dc)
        bud.leaf_delta(self, _G[0], dc, _G[1])

    def prediction(self, x, *, tree=None):
        if self.lay is not None and self._nb_correct_weight >= self._mc_correct_weight:
            return self._nb_counted(x, tree)
        return self._mc()

    def disable_attribute(self, att_id):
        pass


class _RandomFeatures:
    """ARF's leaf: only a random subset of the features is monitored (as tree.nodes.arf_htc_nodes.BaseRandomLeaf)."""

    def _features(self, x, tree):
        fi = self.feature_indices
        if len(fi) == 0:
            sch = tree._schema
            if len(x) >= tree.max_features:
                fi = tuple(sch.canon(a) for a in tree.rng.sample(sorted(x.keys()), k=tree.max_features))
            else:
                fi = tuple(sch.canon(a) for a in sorted(x.keys()))
            self.feature_indices = fi
            if fi:
                _G[1] += 40 + 8 * len(fi)
        return [(a, x[a]) for a in fi if a in x]


class RandomBlockLeaf(_RandomFeatures, BlockLeaf):
    pass


class RandomBlockLeafNB(_RandomFeatures, BlockLeafNB):
    pass


class RandomBlockLeafNBA(_RandomFeatures, BlockLeafNBA):
    pass


class BlockMultiwayBranch(NominalMultiwayBranch):
    """River's multiway split node for a nominal feature, with two differences that leave the routing as it is:
    its growth (a nominal value not seen before gets a new child) is measured and counted, and under a budget with
    no room it tells River that it takes no more branches, so River sends the record down the most common path, as it
    does for a missing feature. The reverse dictionary, used only for printing, is not kept."""

    _bud = None

    def __init__(self, stats, feature, feature_values, depth, *children, **attributes):
        super().__init__(stats, feature, feature_values, depth, *children, **attributes)
        self._r_mapping = None

    def max_branches(self):
        bud = self._bud
        if bud is None or bud.admit_child(self):
            return -1
        return len(self.children)

    def add_child(self, feature_val, child):
        bud = self._bud
        i = len(self.children)
        if bud is None:
            self._mapping[feature_val] = i
            self.children.append(child)
            return
        b0 = _getsizeof(self._mapping) + _getsizeof(self.children)
        self._mapping[bud.schema.value(feature_val)] = i
        self.children.append(child)
        bud.grow("split", _getsizeof(self._mapping) + _getsizeof(self.children) - b0 + nbytes(i))
        bud.settle(child)

    def repr_branch(self, index: int, shorten=False):
        feat_val = next(v for v, i in self._mapping.items() if i == index)
        if shorten:
            return str(feat_val)
        return f"{self.feature} = {feat_val}"


def branch_bytes(b) -> int:
    """Bytes of a split node of its own: the object, its attribute dictionary, the children list, the class counts it
    took over from the leaf it replaced, its threshold, and for a multiway node the value dictionary with its integers.
    Children, the feature name and the nominal values belong to others. The node's attribute dictionary is NOT counted:
    River's walk (gc.get_referents) does not report it for an object whose values are stored in line; and it is not
    touched here (reading __dict__ would create it)."""
    n = _getsizeof(b) + _getsizeof(b.children)
    st = getattr(b, "stats", None)
    if st is not None:
        n += _getsizeof(st) + sum(nbytes(v) for v in st.values())
    n += nbytes(getattr(b, "threshold", None)) + nbytes(getattr(b, "depth", None))
    m = getattr(b, "_mapping", None)
    if m is not None:
        n += _getsizeof(m) + sum(nbytes(i) for i in m.values())
    r = getattr(b, "_r_mapping", None)
    if r is not None:
        n += _getsizeof(r) + sum(nbytes(i) for i in r)
    return n


def _schema_of(model):
    sch = getattr(model, "_schema", None)
    if sch is None:
        try:
            sch = next(iter(model))._schema
        except (TypeError, StopIteration):
            sch = None
    if sch is None:
        sch = model._schema = Schema()
    return sch


def offer_order(model, names):
    """Tell a block model the order in which every record brings its features, when it is known in advance (an ARFF
    header gives it). Leaves then reach their values by position. Without this call nothing is assumed."""
    _schema_of(model).offer_order(names)
    return model


def declare(model, nominal_values: dict):
    """Tell a block model the values of its nominal features when they are known in advance (an ARFF header gives them).
    Features with at most DENSE values then get one count per value at a fixed place; without this call, or for a
    feature that is not named, values are learned as they arrive."""
    sch = getattr(model, "_schema", None)
    if sch is None:
        try:
            sch = next(iter(model))._schema
        except (TypeError, StopIteration):
            sch = None
    if sch is None:
        sch = model._schema = Schema()
    for name, vals in nominal_values.items():
        sch.declare(name, vals)
    return model


def _check(tree):
    if type(tree.splitter) is not GaussianSplitter:
        raise ValueError("the block leaf supports GaussianSplitter only")
    if tree.remove_poor_attrs:
        raise ValueError("the block leaf does not support remove_poor_attrs")


class _BudgetHooks:
    """What a block tree does differently when a Budget is attached (tree._budget). Without one: stock behaviour."""

    _budget = None

    def _branch_selector(self, numerical_feature=True, multiway_split=False):
        if not numerical_feature and multiway_split:
            return BlockMultiwayBranch
        return super()._branch_selector(numerical_feature, multiway_split)

    def _enforce_size_limit(self):
        bud = self._budget
        if bud is None:
            return super()._enforce_size_limit()
        # River's own per-tree limit is off under a budget. What stock does here on any stream shorter than its
        # size-check period is kept: leaves it deactivated itself (pre-pruning) are activated again.
        if self._n_inactive_leaves > 0:
            for leaf in self._root.iter_leaves():
                if leaf.lay is None and leaf.fz is None and leaf.depth < self.max_depth:
                    leaf.activate()
                    self._n_active_leaves += 1
                    self._n_inactive_leaves -= 1

    def _estimate_model_size(self):
        if self._budget is None:
            return super()._estimate_model_size()

    def _attempt_to_split(self, leaf, parent, parent_branch, **kwargs):
        bud = self._budget
        if bud is None:
            return super()._attempt_to_split(leaf, parent, parent_branch, **kwargs)
        # River's HoeffdingTreeClassifier._attempt_to_split (0.27.0), with the byte count asked before the split
        if not leaf.observed_class_distribution_is_pure():
            split_criterion = self._new_split_criterion()
            best_split_suggestions = leaf.best_split_suggestions(split_criterion, self)
            best_split_suggestions.sort()
            should_split = False
            if len(best_split_suggestions) < 2:
                should_split = len(best_split_suggestions) > 0
            else:
                hoeffding_bound = self._hoeffding_bound(
                    split_criterion.range_of_merit(leaf.stats), self.delta, leaf.total_weight)
                best_suggestion = best_split_suggestions[-1]
                second_best_suggestion = best_split_suggestions[-2]
                if best_suggestion.merit - second_best_suggestion.merit > hoeffding_bound or hoeffding_bound < self.tau:
                    should_split = True
            if should_split:
                split_decision = best_split_suggestions[-1]
                if split_decision.feature is None:
                    p0 = leaf._parts()
                    leaf.deactivate()
                    bud.leaf_changed(leaf, p0)
                    self._n_inactive_leaves += 1
                    self._n_active_leaves -= 1
                else:
                    if not bud.admit_split(leaf, split_decision, self):
                        return
                    branch = self._branch_selector(split_decision.numerical_feature, split_decision.multiway_split)
                    leaves = tuple(self._new_leaf(initial_stats, parent=leaf)
                                   for initial_stats in split_decision.children_stats)
                    new_split = split_decision.assemble(branch, leaf.stats, leaf.depth, *leaves, **kwargs)
                    if branch is BlockMultiwayBranch:
                        new_split._bud = bud
                    self._n_active_leaves -= 1
                    self._n_active_leaves += len(leaves)
                    if parent is None:
                        self._root = new_split
                    else:
                        parent.children[parent_branch] = new_split
                    bud.split_done(leaf, new_split)
                self._enforce_size_limit()

    def _learn_counted(self, x, y, w):
        """River's learn_one, with the tree's own set of classes measured (it is River that adds to it)."""
        bud = self._budget
        cs = self.classes
        if bud is None or y in cs:
            return HoeffdingTreeClassifier.learn_one(self, x, y, w=w)
        b0 = _getsizeof(cs)
        HoeffdingTreeClassifier.learn_one(self, x, y, w=w)
        own = 0 if self._schema.objs.get(y) is y else _getsizeof(y)     # the schema's own object is counted there
        bud.grow("trees", _getsizeof(cs) - b0 + own)


class BlockHoeffdingTreeClassifier(_BudgetHooks, HoeffdingTreeClassifier):
    """River's Hoeffding tree classifier with block leaves. A subclass never uses River's compiled tree."""

    def __init__(self, grace_period: int = 200, max_depth: int | None = None, split_criterion: str = "info_gain",
                 delta: float = 1e-7, tau: float = 0.05, leaf_prediction: str = "nba", nb_threshold: int = 0,
                 nominal_attributes: list | None = None, splitter=None, binary_split: bool = False,
                 min_branch_fraction: float = 0.01, max_share_to_split: float = 0.99, max_size: float = 100.0,
                 memory_estimate_period: int = 1000000, stop_mem_management: bool = False,
                 remove_poor_attrs: bool = False, merit_preprune: bool = True, schema_key=None):
        super().__init__(grace_period=grace_period, max_depth=max_depth, split_criterion=split_criterion, delta=delta,
                         tau=tau, leaf_prediction=leaf_prediction, nb_threshold=nb_threshold,
                         nominal_attributes=nominal_attributes, splitter=splitter, binary_split=binary_split,
                         min_branch_fraction=min_branch_fraction, max_share_to_split=max_share_to_split,
                         max_size=max_size, memory_estimate_period=memory_estimate_period,
                         stop_mem_management=stop_mem_management, remove_poor_attrs=remove_poor_attrs,
                         merit_preprune=merit_preprune)
        self.schema_key = schema_key
        self._schema = schema_for(schema_key)
        _check(self)

    def _new_leaf(self, initial_stats=None, parent=None):
        if initial_stats is None:
            initial_stats = {}
        depth = 0 if parent is None else parent.depth + 1
        if self._leaf_prediction == self._MAJORITY_CLASS:
            leaf = BlockLeaf(initial_stats, depth, self._schema)
        elif self._leaf_prediction == self._NAIVE_BAYES:
            leaf = BlockLeafNB(initial_stats, depth, self._schema)
        else:
            leaf = BlockLeafNBA(initial_stats, depth, self._schema)
        if self._budget is not None:
            self._budget.leaf_born(leaf)
        return leaf

    def learn_one(self, x, y, *, w=1.0):
        self._learn_counted(x, y, w)
        bud = self._budget
        if bud is not None and bud.model is self:
            bud.after_record()


class BlockARFTree(_BudgetHooks, BaseTreeClassifier):
    """ARF's tree with block leaves; the forest gives all its trees one Schema."""

    _schema = None

    def _native_backend_is_compatible(self):
        return False

    def _new_leaf(self, initial_stats=None, parent=None):
        if initial_stats is None:
            initial_stats = {}
        depth = 0 if parent is None else parent.depth + 1
        if self._leaf_prediction == self._MAJORITY_CLASS:
            leaf = RandomBlockLeaf(initial_stats, depth, self._schema)
        elif self._leaf_prediction == self._NAIVE_BAYES:
            leaf = RandomBlockLeafNB(initial_stats, depth, self._schema)
        else:
            leaf = RandomBlockLeafNBA(initial_stats, depth, self._schema)
        if self._budget is not None:
            self._budget.leaf_born(leaf)
        return leaf

    def learn_one(self, x, y, *, w=1.0):
        self._learn_counted(x, y, w)


class BlockARFClassifier(ARFClassifier):
    """River's adaptive random forest with block leaves. Same arguments; nothing else changes."""

    def _new_base_model(self):
        if getattr(self, "_schema", None) is None:
            self._schema = Schema()
        t = BlockARFTree(
            max_features=self.max_features, grace_period=self.grace_period, split_criterion=self.split_criterion,
            delta=self.delta, tau=self.tau, leaf_prediction=self.leaf_prediction, nb_threshold=self.nb_threshold,
            nominal_attributes=self.nominal_attributes, splitter=self.splitter, max_depth=self.max_depth,
            binary_split=self.binary_split, min_branch_fraction=self.min_branch_fraction,
            max_share_to_split=self.max_share_to_split, max_size=self.max_size,
            memory_estimate_period=self.memory_estimate_period, stop_mem_management=self.stop_mem_management,
            remove_poor_attrs=self.remove_poor_attrs, merit_preprune=self.merit_preprune, rng=self._rng,
        )
        t._schema = self._schema
        bud = self.__dict__.get("_budget")
        t._budget = bud
        _check(t)
        if bud is not None:
            bud.tree_born(t)          # River made a tree: counted at once, and room is made at once
        return t

    def learn_one(self, x, y, **kwargs):
        super().learn_one(x, y, **kwargs)
        bud = self.__dict__.get("_budget")
        if bud is not None:
            bud.after_record()


class BlockBaggingClassifier(BaggingClassifier):
    """River's online bagging; only adds the per-record call of an attached Budget. Give it a block tree."""

    def learn_one(self, x, y, **kwargs):
        super().learn_one(x, y, **kwargs)
        bud = self.__dict__.get("_budget")
        if bud is not None:
            bud.after_record()
