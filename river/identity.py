# Stock River (Python tree forced) against the block version, record by record on one stream:
# the class probabilities must be the same dictionaries (same keys, same order, same bits). Also sizes and times.
import argparse, os, sys, time, struct
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from river import tree, ensemble, forest
from bme.block import BlockHoeffdingTreeClassifier, BlockARFClassifier, BlockBaggingClassifier
from bme.budget import Budget
P = argparse.ArgumentParser()
for k, d in (('data', None), ('method', 'HT'), ('trees', 10), ('seed', 1009), ('limit', 10**9), ('every', 5000), ('leaf', 'nba'), ('binary', 0), ('budget_mb', 0.0), ('declare', 1), ('order', -1)):
    P.add_argument('--' + k, default=d, type=type(d) if d is not None else str)
a = P.parse_args()
names, nominal, rows, data = [], [], [], False; declared = {}
for line in open(a.data, encoding='utf-8', errors='replace'):
    s = line.strip()
    if not s or s.startswith('%'): continue
    if data:
        rows.append(s.split(','))
        if len(rows) >= a.limit: break
    elif s.lower().startswith('@attribute'):
        p = s.split(None, 2); names.append(p[1].strip("'\"")); nominal.append(p[2].lstrip().startswith('{'))
        if nominal[-1]: declared[names[-1]] = [v.strip().strip("'\"") for v in p[2].strip().lstrip('{').rstrip('}').split(',')]
    elif s.lower().startswith('@data'): data = True
C = len(names) - 1; feats = names[:C]; nom = [feats[i] for i in range(C) if nominal[i]]
D = [({feats[i]: (r[i].strip() if nominal[i] else float(r[i])) for i in range(C) if r[i].strip() != '?'}, r[C].strip()) for r in rows]
kw = dict(nominal_attributes=nom, leaf_prediction=a.leaf, binary_split=bool(a.binary))
def make(block):
    if a.method == 'HT':
        return BlockHoeffdingTreeClassifier(**kw) if block else tree.HoeffdingTreeClassifier(memory_estimate_period=1_000_001, **kw)
    if a.method == 'BAG':
        b = BlockHoeffdingTreeClassifier(schema_key=f'bag{a.seed}', **kw) if block else tree.HoeffdingTreeClassifier(memory_estimate_period=1_000_001, **kw)
        return (BlockBaggingClassifier if block else ensemble.BaggingClassifier)(b, n_models=a.trees, seed=a.seed)
    if a.method == 'ARF':
        return (BlockARFClassifier if block else forest.ARFClassifier)(n_models=a.trees, seed=a.seed, memory_estimate_period=2_000_001, **kw)
A, B = make(False), make(True); ta = tb = 0.0
if a.declare:
    from bme.block import declare
    declare(B, {k: v for k, v in declared.items() if k in nom})
if a.order == 1 or (a.order < 0 and a.declare):      # the header's order of the features, offered with its declared values
    from bme.block import offer_order
    offer_order(B, feats)
bud = Budget(a.budget_mb * 1e6).attach(B)._budget if a.budget_mb else None; diff = 0; first = None
bits = lambda p: [(k, struct.pack('<d', v)) for k, v in p.items()]
def shape(m):
    T = [m] if a.method == 'HT' else list(m)
    T = [t for t in T if getattr(t, '_root', None) is not None]
    return sum(t.n_branches for t in T), sum(t.n_leaves for t in T), sum(getattr(t, '_native_model', None) is not None for t in T)
for i, (x, y) in enumerate(D):
    t = time.perf_counter(); pa = A.predict_proba_one(x); A.learn_one(x, y); ta += time.perf_counter() - t
    t = time.perf_counter(); pb = B.predict_proba_one(x); B.learn_one(x, y); tb += time.perf_counter() - t
    if bits(pa) != bits(pb):
        diff += 1
        if first is None: first = (i + 1, pa, pb)
    n = i + 1
    if n % a.every == 0 or n == len(D):
        sa, sb = A._raw_memory_usage, B._raw_memory_usage
        print(f'n={n} different={diff} stock: {ta:.1f}s {sa/1e6:.2f}MB {shape(A)} | block: {tb:.1f}s {sb/1e6:.2f}MB {shape(B)} | size ratio {sb/sa:.3f} time ratio {tb/max(ta,1e-9):.2f}', flush=True)
if bud: print(bud.line())
print('RESULT', a.data.split('/')[-1], a.method, a.trees, a.leaf, 'binary' if a.binary else 'multiway', 'records', len(D), 'DIFFERENT', diff, 'first', first)
