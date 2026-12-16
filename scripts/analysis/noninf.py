# Non-inferiority of ours (ARF, bounded) vs stock ARF, three margins. One-sided Wilcoxon over streams:
# H0: loss >= delta  vs  H1: loss < delta, i.e. test d = (ours - stock) + delta > 0. Streams = blocks (seed medians).
import numpy as np, pandas as pd
from scipy.stats import wilcoxon
d = pd.read_csv('checks/vm/grid_arf_runs.csv'); d = d[d.s != 'A']
st = d[d.method == 'MOA']; ou = d[d.method == 'Bound']
ht = pd.read_csv('checks/vm/grid_final_runs_timed.csv'); ht = ht[(ht.learner == 'HT') & (ht.method == 'MOA')].copy()
ht['s'] = ht.tag.str.split('_').str[0]; htA = ht.groupby('s').auc.median()
# seed margin: per stream, mean absolute pairwise AUC difference between stock seeds
def pair(x):
    v = x.values; return np.mean([abs(a - b) for i, a in enumerate(v) for b in v[i + 1:]]) if len(v) > 1 else np.nan
seedm = st.groupby('s').auc.apply(pair); stA = st.groupby('s').auc.median()
out = open('checks/vm/noninf.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
P('seeds', sorted(d.seed.unique()), '| streams', len(stA))
P('per stream: stock AUC, HT AUC, gap forest-HT, seed margin')
P(pd.DataFrame(dict(stock=stA, ht=htA.reindex(stA.index), gap=stA - htA.reindex(stA.index), seed_margin=seedm)).round(4).to_string())
rows = []
for pct, x in ou.groupby('pct'):
    loss = stA - x.groupby('s').auc.median()           # positive = ours worse
    b = pct / 100
    for name, dl in [('seed variation', seedm), ('0.01 AUC', pd.Series(0.01, index=stA.index)),
                     ('budget share', (1 - b) * (stA - htA.reindex(stA.index)))]:
        z = (dl - loss).dropna(); p = wilcoxon(z, alternative='greater').pvalue
        rows.append(dict(budget=f'{pct}%', margin=name, delta_med=dl.median(), loss_med=loss.median(),
                         within=f'{int((loss < dl).sum())}/{len(z)}', p=p))
R = pd.DataFrame(rows)
for m in R.margin.unique():  # Holm over the three budgets per margin
    i = R.index[R.margin == m]; ps = R.loc[i, 'p'].values; o = np.argsort(ps); adj = np.empty(3); run = 0
    for k, j in enumerate(o): run = max(run, (3 - k) * ps[j]); adj[j] = min(1, run)
    R.loc[i, 'p_holm'] = adj
P('\nNon-inferiority (H1: loss < delta), loss = stock - ours, medians over 11 streams')
P(R.round(4).to_string(index=False))
