"""Verifier for the River build: every object River's own walk reaches from the model is given to ONE of the parts the
budget counts, by who owns it, and the measured parts are set against the counted parts.

measure(budget)  -> measured bytes per part; their sum must equal River's _raw_memory_usage exactly (checked).
compare(budget)  -> for every part: measured, counted from the state (Budget.recount), and the running counter.

A part FAILS when its measured size is above its count. The total must also hold: measured total <= count.
This file measures only: it shares no arithmetic with the count (no formula of block.py or budget.py is used here).
"""
from __future__ import annotations

import gc
import pickle
import sys
import types

from river.tree.nodes.branch import DTBranch

from .block import EMPTY
from .budget import PARTS

_SKIP = (type, types.ModuleType, types.FunctionType)


def _size(o):
    s = sys.getsizeof(o)
    if type(o).__module__.startswith("river._river_rust."):
        try:
            s = max(s, len(pickle.dumps(o, protocol=pickle.HIGHEST_PROTOCOL)))
        except (pickle.PickleError, TypeError):
            pass
    return s


def measure(bud):
    model, sch = bud.model, bud.schema
    trees = bud.trees()
    seen: set = set()
    out = dict.fromkeys(PARTS, 0)
    nobj = dict.fromkeys(PARTS, 0)

    def claim(roots, part, st):
        """st: a set of ids not to enter; a root is always entered."""
        rid = {id(o) for o in roots}
        pending = list(roots)
        while pending:
            nxt = []
            for o in pending:
                if isinstance(o, _SKIP) or id(o) in seen or (id(o) in st and id(o) not in rid):
                    continue
                seen.add(id(o))
                # Python's shared small integers belong to nobody: they are given to "own", where the count keeps them
                # so do None, the empty tuple and the booleans: one object each for the whole process
                p = "own" if ((type(o) is int and -5 <= o <= 256) or o is None or o is () or o is True or o is False) else part
                out[p] += _size(o)
                nobj[p] += 1
                if not type(o).__module__.startswith("river._river_rust."):
                    nxt.extend(gc.get_referents(o))
            pending = nxt

    leaves, branches = [], []
    for t in trees:
        root = getattr(t, "_root", None)
        if root is None:
            continue
        stack = [root]
        while stack:
            n = stack.pop()
            if isinstance(n, DTBranch):
                branches.append(n)
                stack.extend(c for c in n.children if c is not None)
            else:
                leaves.append(n)
    nodes = leaves + branches
    outside = {id(o) for o in [bud, model] + trees + nodes}     # built once: one set for all claims
    # 1. the schema: tables, canonical objects, layouts (a weak table does not lead to its layouts: they are named)
    claim([sch], "schema", outside)
    claim(list(sch.layouts.values()), "schema", outside)
    # 2. leaves: arrays, class counts, the object
    for leaf in leaves:
        claim([a for a in (leaf.fx, leaf.nk, leaf.na, leaf.nc, leaf.da, leaf.dv) if a is not None] + ([leaf.cl] if leaf.cl else []), "arrays", outside)
    for leaf in leaves:
        claim([leaf.sw], "counts", outside)
    if any(leaf.lay is EMPTY for leaf in leaves):     # the shared empty layout, when some leaf still points at it
        claim([EMPTY], "schema", outside)
    for leaf in leaves:
        claim([leaf], "leaf", outside)
    # 3. split nodes
    for b in branches:
        claim([b], "split", outside)
    # 4. this budget object, then the model's own things, then the trees
    outside.add(id(sch))
    claim([bud], "own", outside)
    if not hasattr(model, "_root"):
        claim([model], "small", outside)
    for t in trees:
        claim([t], "trees", outside)
    total = sum(out.values())
    return out, nobj, total, len(leaves), len(branches)


def compare(bud):
    """Returns (rows, measured_total, river_total). A row: part, measured, counted from state, running counter."""
    running = dict(bud.parts)
    measured, nobj, total, nl, nb = measure(bud)
    state = bud.recount()
    river = bud.model._raw_memory_usage
    rows = [(k, measured[k], state[k], running[k], nobj[k]) for k in PARTS]
    return rows, total, river, nl, nb
