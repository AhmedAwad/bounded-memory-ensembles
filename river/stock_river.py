# Stock River on one stream, measured the way our MOA runner measures (test, then train; scores of the minority class kept;
# AUC by ranks over the whole stream; G-mean and minority recall from the predictions).
# Learners: HT = tree.HoeffdingTreeClassifier, BAG = ensemble.BaggingClassifier of Hoeffding trees, ARF = forest.ARFClassifier.
# River has no OOB / UOB learner; BAG is River's plain online bagging, NOT the same learner.
# Everything else is River's defaults (nothing tuned). Size: process memory (RSS) at every check, minus RSS before the first
# record; River's own object walk (_raw_memory_usage) at every check while a walk stays under WALK_MAX seconds, and at the end.
# Guards: stops when RSS passes --rss_gb or learn time passes --limit_s; a stop is reported, not hidden.
import argparse, os, sys, time, psutil, numpy as np
from scipy.stats import rankdata
import river
from river import tree, ensemble, forest
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

P = argparse.ArgumentParser()
for k, d in (('data', None), ('name', None), ('method', 'HT'), ('trees', 1), ('seed', 1009), ('limit', 10**9), ('every', 500), ('out', None), ('rss_gb', 10.0), ('limit_s', 14400.0), ('python_tree', 0), ('block', 0), ('budget', 0), ('policies', ''), ('verify', 0), ('declare', 1), ('order', 1), ('rival', '')):
    P.add_argument('--' + k, default=d, type=type(d) if d is not None else str)
a = P.parse_args(); WALK_MAX = 120.0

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
D = []
for r in rows:
    x = {}
    for i in range(C):
        v = r[i].strip()
        if v == '?': continue                      # a missing value: the feature is left out, River's own convention
        x[feats[i]] = v if nominal[i] else float(v)
    D.append((x, r[C].strip()))
del rows
ys = [y for _, y in D]; lab = sorted(set(ys)); cnt = {c: ys.count(c) for c in lab}; mino = min(lab, key=lambda c: cnt[c])

# --python_tree 1: River 0.27.0 is made to use its Python tree, not the compiled one, by a size-check period one off the default
# (1,000,001 for a tree, 2,000,001 for ARF); nothing else changes.
KT = {'memory_estimate_period': 1_000_001} if a.python_tree else {}; KA = {'memory_estimate_period': 2_000_001} if a.python_tree else {}
# --rival RiverLimit: River's own per-tree limit at budget / trees, checked every 100 records (the MOA grid's "-m budget/trees -e 100").
# --rival LeafCap: stock storage, whole-model size every 100 records, least promising leaves frozen (rivals.py). Both need --budget, no --block.
cap = None
if a.rival == 'RiverLimit': KT = KA = {'max_size': a.budget / a.trees / 2**20, 'memory_estimate_period': 100}
elif a.rival == 'LeafCap':
    import rivals; rivals.switch_off_rivers_reactivation(); cap = rivals.LeafCap(a.budget)
    KT = {'memory_estimate_period': 1_000_001}; KA = {'memory_estimate_period': 2_000_001}
elif a.rival: raise ValueError(a.rival)
if a.rival and (a.block or not a.budget): raise ValueError('a rival runs on stock River and needs --budget')
def make():
    if a.method == 'HT': return tree.HoeffdingTreeClassifier(nominal_attributes=nom, **KT)
    if a.method == 'BAG': return ensemble.BaggingClassifier(tree.HoeffdingTreeClassifier(nominal_attributes=nom, **KT), n_models=a.trees, seed=a.seed)
    if a.method == 'ARF': return forest.ARFClassifier(n_models=a.trees, nominal_attributes=nom, seed=a.seed, **KA)
    raise ValueError(a.method)
# --block 1: our compact leaves (bme/block.py). --budget BYTES: one budget for the whole model (bme/budget.py), with
# --policies Name,Name (slots not named keep the default: FullBlockWakeCost, AdmitAll, LeastUsefulFirst, ProtectForGracePeriod, FixedLevels).
bud = None
if a.block:
    from bme import block as bb, budget as bg
    def make():
        if a.method == 'HT': return bb.BlockHoeffdingTreeClassifier(nominal_attributes=nom)
        if a.method == 'BAG': return bb.BlockBaggingClassifier(bb.BlockHoeffdingTreeClassifier(nominal_attributes=nom, schema_key=f'{a.name}'), n_models=a.trees, seed=a.seed)
        if a.method == 'ARF': return bb.BlockARFClassifier(n_models=a.trees, nominal_attributes=nom, seed=a.seed)
m = make()
if a.block and a.declare:      # a schema is available (the ARFF header): features with few declared values get fixed places
    bb.declare(m, {k: v for k, v in declared.items() if k in nom})
if a.block and a.order:        # the header also gives the order of the features: leaves reach their values by position
    bb.offer_order(m, feats)
if a.budget and a.block:
    P = [getattr(bg, n)() for n in a.policies.split(',') if n]
    slot = lambda *names: next((p for p in P if type(p).__name__ in names), None)
    pol = bg.Policies(wake_cost=slot('FullBlockWakeCost', 'EmptyWakeCost'), admission=slot('AdmitAll', 'AdmitAboveLastFrozen'), protection=slot('ProtectForGracePeriod', 'NoProtection'))
    bud = bg.Budget(a.budget, pol); bud.attach(m)
vchk = 0; vbad = []; vbad2 = []
if a.budget and a.block:
    from bme import verify as vf
    vmax = dict.fromkeys(bg.PARTS, -10**18); vrun = dict.fromkeys(bg.PARTS, -10**18); vlow = dict.fromkeys(bg.PARTS, 10**18)
proc = psutil.Process(os.getpid()); base = proc.memory_info().rss; over = 0; nchk = 0; ratio = 0.0; gap_hi = -10**18; gap_lo = 10**18

def trees_of(m):
    if a.method == 'HT': return [m]
    L = list(m)
    if a.method == 'ARF' and getattr(m, '_background', None): L += [b for b in m._background if b is not None]
    return L
def shape(m):
    T = [t for t in trees_of(m) if getattr(t, '_root', None) is not None]
    return len(T), sum(t.n_branches for t in T), sum(t.n_leaves for t in T)

out = open(a.out, 'w'); out.write('stream,method,trees,seed,n,rss_bytes,walk_bytes,walk_s,live_trees,decision_nodes,leaves,tp,fn,tn,fp,learn_ms,status\n')
n_all = len(D); score = np.zeros(n_all, dtype=np.float32); tp = fn = tn = fp = 0; learn = 0.0; peak_rss = 0; peak_walk = 0; walk_on = True; status = 'FINISHED'; done = 0
print(f'START,{a.name},{a.method},trees={a.trees},seed={a.seed},n={n_all},features={C},nominal={len(nom)},minority={mino},share={cnt[mino]/n_all:.4f},river={river.__version__},python={sys.version.split()[0]}', flush=True)
for i, (x, y) in enumerate(D):
    t0 = time.perf_counter()
    p = m.predict_proba_one(x)
    if p:
        tot = sum(p.values()); sc = p.get(mino, 0.0) / tot if tot > 0 else 0.0; pred = max(p, key=p.get)
    else:
        sc = 0.0; pred = None
    score[i] = sc if sc == sc else 0.0
    if y == mino:
        if pred == y: tp += 1
        else: fn += 1
    else:
        if pred == y: tn += 1
        else: fp += 1
    m.learn_one(x, y); learn += time.perf_counter() - t0
    if cap is not None and (i + 1) % cap.every == 0:      # the rival's own size check is part of its learning time
        t0 = time.perf_counter(); peak_walk = max(peak_walk, cap.enforce(m, trees_of(m))); learn += time.perf_counter() - t0
    n = i + 1; done = n; last = n == n_all
    rss = None
    if n % 50 == 0 or last:
        rss = proc.memory_info().rss - base; peak_rss = max(peak_rss, rss)
        if rss + base > a.rss_gb * 2**30: status = 'STOPPED_MEMORY'
        if learn > a.limit_s: status = 'STOPPED_TIME'
    if n % a.every == 0 or last or status != 'FINISHED':
        if rss is None:        # a check that does not fall on a multiple of 50 records
            rss = proc.memory_info().rss - base; peak_rss = max(peak_rss, rss)
        wb, ws = -1, 0.0
        if walk_on or last or status != 'FINISHED':
            t1 = time.perf_counter(); wb = m._raw_memory_usage; ws = time.perf_counter() - t1; peak_walk = max(peak_walk, wb)
            if ws > WALK_MAX: walk_on = False
            if a.rival: nchk += 1; over += wb > a.budget; ratio = max(ratio, wb / a.budget)
            if bud is not None:        # the runner's own check: River's walk against the budget and against the count
                nchk += 1; over += wb > bud.B; ratio = max(ratio, wb / bud.B); g = wb - (bud.count - bud.reserved); gap_hi = max(gap_hi, g); gap_lo = min(gap_lo, g)
                if a.verify:           # measured parts against counted parts (bme/verify.py)
                    rows, mt, rv, nl_, nb_ = vf.compare(bud); vchk += 1
                    if mt != rv: vbad.append(f'n={n}: parts sum {mt} != walk {rv}')
                    for k, meas, state, run, no in rows:
                        vmax[k] = max(vmax[k], meas - state); vrun[k] = max(vrun[k], meas - run); vlow[k] = min(vlow[k], meas - state)
                        if meas > state: vbad.append(f'n={n}: {k} measured {meas} > counted from state {state}')
                        if meas > run: vbad2.append(f'n={n}: {k} measured {meas} > running counter {run}')
        lt, dn, lf = shape(m)
        out.write(f'{a.name},{a.method},{a.trees},{a.seed},{n},{rss},{wb},{ws:.2f},{lt},{dn},{lf},{tp},{fn},{tn},{fp},{learn*1000:.0f},{status if (last or status != "FINISHED") else "running"}\n'); out.flush()
        print(f'CHECK,n={n},learn_s={learn:.1f},rss_MB={rss/1e6:.1f},walk_MB={wb/1e6:.2f},walk_s={ws:.1f},nodes={dn},leaves={lf}', flush=True)
    if status != 'FINISHED': break
out.close()
yb = np.array([1 if y == mino else 0 for _, y in D[:done]]); r = rankdata(score[:done]); npos = int(yb.sum()); nneg = done - npos
auc = (r[yb == 1].sum() - npos * (npos + 1) / 2.0) / (npos * nneg) if npos and nneg else float('nan')
rec = tp / max(tp + fn, 1); sp = tn / max(tn + fp, 1); lt, dn, lf = shape(m); comp = sum(getattr(t, '_native_model', None) is not None for t in trees_of(m))
if a.rival:
    print(f'RIVAL,{a.rival},budget={a.budget}' + (f',max_size_MiB_per_tree={a.budget / a.trees / 2**20:.6f},check_every=100' if cap is None else ''), flush=True)
    if cap is not None: print(cap.line(), flush=True)
    print(f'BOUNDAUDIT,checks={nchk},true_over_budget={over},max_true_over_budget={ratio:.3f}', flush=True)
if bud is not None:
    print(bud.line(), flush=True)
    print(f'BOUNDAUDIT,checks={nchk},true_over_budget={over},max_true_over_budget={ratio:.3f},max_true_minus_count={gap_hi},min_true_minus_count={gap_lo}', flush=True)
    if a.verify:
        print(f'VERIFY,checks={vchk},parts_above_state_count={len(vbad)},parts_above_running_counter={len(vbad2)}', flush=True)
        print('VERIFY_max_measured_minus_state,' + ','.join(f'{k}={v}' for k, v in vmax.items()), flush=True)
        print('VERIFY_min_measured_minus_state,' + ','.join(f'{k}={v}' for k, v in vlow.items()), flush=True)
        print('VERIFY_max_measured_minus_running,' + ','.join(f'{k}={v}' for k, v in vrun.items()), flush=True)
        for l in (vbad + vbad2)[:12]: print('VERIFY_FAIL,' + l, flush=True)
print(f'TREES,compiled={comp},of={len(trees_of(m))},python_tree={a.python_tree}', flush=True)
print(f'RESULT,{a.name},{a.method},River{river.__version__},{a.trees},{a.seed},n={done},of={n_all},status={status},recall={rec:.4f},gmean={(rec*sp)**.5:.4f},auc={auc:.4f},acc={(tp+tn)/done:.4f},'
      f'peak_rss_MB={peak_rss/1e6:.2f},peak_walk_MB={peak_walk/1e6:.2f},splits={dn},leaves={lf},learn_s={learn:.1f}', flush=True)
