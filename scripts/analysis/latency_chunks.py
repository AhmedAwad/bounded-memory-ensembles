# Chunk-level latency from existing run logs (no new runs). Each run log has cumulative learn_ms at ~200 points; per chunk:
# mean learning time per instance = d(learn_ms)/d(n). Per run: p50/p90/p95/p99/max over chunks (first chunk dropped: JVM warm-up).
# Ours: chunks from the timing reruns where they exist (same source as the reported times). Output: checks/vm/latency_chunks.txt, latency_chunks_runs.csv
import glob, os
import pandas as pd, numpy as np
B = 'checks/vm/'
LBL = dict(Bound='Ours', MoaLim='MOA limit', Cap='Leaf cap', Fewer='Fewer trees', MOA='Stock')
csvs = {}
for f in glob.glob(B + '*/results/*/*.csv'):
    top = f.replace('\\', '/').split('/')[-4]
    if 'failed' in top: continue
    csvs[(top, os.path.basename(f)[:-4])] = f
timing = {t: f for (top, t), f in csvs.items() if top.startswith('timing_') and not top.startswith('timing_arf')}  # ARF ours: final-build runs (timing_arf was the old build)
a = pd.read_csv(B + 'grid_arf_runs.csv'); a['learner'] = 'ARF'
b = pd.read_csv(B + 'grid_final_runs.csv')
b['top'] = b.stage  # grid_final stage = folder name under results; top folder has the same name except the VM1 rerun
d = pd.concat([a.assign(top=a.stage), b], ignore_index=True)
rows = []
for r in d.itertuples():
    f = timing.get(r.tag) if r.method == 'Bound' else None
    src = 'timing' if f else 'grid'
    f = f or csvs.get((r.top, r.tag))
    if f is None: continue
    c = pd.read_csv(f, usecols=['n', 'learn_ms'])
    c = c.drop_duplicates('n')
    dn, dt = np.diff(c.n.values), np.diff(c.learn_ms.values)
    us = (dt / np.maximum(dn, 1) * 1000.0)[1:]  # microseconds per instance, warm-up chunk dropped
    if len(us) < 20: continue
    q = np.percentile(us, [50, 90, 95, 99])
    rows.append(dict(learner=r.learner, s=r.s, method=r.method, pct=r.pct, seed=r.seed, src=src, chunks=len(us),
                     p50=q[0], p90=q[1], p95=q[2], p99=q[3], max=us.max(), mean=us.mean()))
R = pd.DataFrame(rows); R.to_csv(B + 'latency_chunks_runs.csv', index=False)
out = open(B + 'latency_chunks.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
pd.set_option('display.width', 250)
P('runs with chunk data:', len(R), '| median chunks per run:', int(R.chunks.median()), '| ours from timing reruns:', int(((R.method == 'Bound') & (R.src == 'timing')).sum()), 'of', int((R.method == 'Bound').sum()))
st = R[R.method == 'MOA'].set_index(['learner', 's', 'seed'])
for k in ['p50', 'p90', 'p95', 'p99', 'max']:
    R[k + '_x'] = R[k].values / st[k].reindex(list(zip(R.learner, R.s, R.seed))).values
P('\nRatio to stock of the per-run chunk percentile; median over streams (seed-median first). Stock row: absolute microseconds per instance, median over streams.')
for L in ['ARF', 'OOB', 'UOB', 'HT']:
    x = R[R.learner == L]
    g = x.groupby(['s', 'method', 'pct'])[['p50', 'p90', 'p95', 'p99', 'max', 'p50_x', 'p90_x', 'p95_x', 'p99_x', 'max_x']].median().reset_index()
    out_rows = []
    s0 = g[g.method == 'MOA']
    out_rows.append(dict(budget='stock', method='Stock', **{k: f'{s0[k].median():.0f} us' for k in ['p50', 'p90', 'p95', 'p99', 'max']}))
    for pct in [50, 25, 10]:
        for m in ['Bound', 'MoaLim', 'Cap', 'Fewer']:
            y = g[(g.method == m) & (g.pct == pct)]
            if y.empty: continue
            out_rows.append(dict(budget=f'{pct}%', method=LBL[m], **{k: f'{y[k + "_x"].median():.2f}x' for k in ['p50', 'p90', 'p95', 'p99', 'max']}))
    P(f'\n== {L} ({x.s.nunique()} streams, {x.seed.nunique()} seed(s); AmazonEmployee ARF has no stock, so no ratio there)')
    P(pd.DataFrame(out_rows).to_string(index=False))
P('\nOurs: p99 ratio to stock per stream (median over seeds)')
o = R[R.method == 'Bound'].groupby(['learner', 's', 'pct']).p99_x.median().unstack('pct')[[50, 25, 10]].round(2)
P(o.to_string())
P('\nSpread of p99 ratio over streams (min / median / max) for ours and rivals')
g = R.groupby(['learner', 's', 'method', 'pct']).p99_x.median().reset_index()
P(g[g.method != 'MOA'].groupby(['learner', 'method', 'pct']).p99_x.agg(['min', 'median', 'max']).round(2).to_string())
out.close()
