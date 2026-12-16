# (1) Bayesian signed-rank test with ROPE (Benavoli et al. 2017, JMLR), ours vs stock ARF, blocks = 11 streams
#     (per-stream median over seeds). Dirichlet process: pseudo-observation z0=0 with prior weight s, Monte Carlo.
#     Reports posterior P(ours worse), P(practically equal), P(ours better) and the probability each region is largest.
# (2) Non-inferiority, fixed-fraction margin (clinical "effect retention"): ours must keep >= 50% of the stock forest's
#     AUC gain over a single Hoeffding tree on each stream. One-sided Wilcoxon over streams, Holm over 3 budgets.
import numpy as np, pandas as pd
from scipy.stats import wilcoxon
rng = np.random.default_rng(1)
d = pd.read_csv('checks/vm/grid_arf_runs.csv'); d = d[d.s != 'A']
stA = d[d.method == 'MOA'].groupby('s').auc.median()
ht = pd.read_csv('checks/vm/grid_final_runs_timed.csv'); ht = ht[(ht.learner == 'HT') & (ht.method == 'MOA')].copy()
ht['s'] = ht.tag.str.split('_').str[0]; htA = ht.groupby('s').auc.median().reindex(stA.index)
def bsr(x, rope, s=0.5, n=50000):
    z = np.concatenate([[0.0], x]); w = rng.dirichlet(np.concatenate([[s], np.ones(len(x))]), n)
    S = z[:, None] + z[None, :]
    L = (S < -2 * rope).astype(float); R = (S > 2 * rope).astype(float); E = 1 - L - R
    pl = np.einsum('ki,ij,kj->k', w, L, w); pr = np.einsum('ki,ij,kj->k', w, R, w); pe = np.einsum('ki,ij,kj->k', w, E, w)
    m = np.argmax(np.stack([pl, pe, pr]), axis=0)
    return pl.mean(), pe.mean(), pr.mean(), (m == 0).mean(), (m == 1).mean(), (m == 2).mean()
out = open('checks/vm/rope.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
P('ARF, seeds', sorted(d.seed.unique()), ', 11 streams; diff = ours - stock (per-stream seed medians)')
rows, nirows = [], []
for pct, x in d[d.method == 'Bound'].groupby('pct'):
    oA = x.groupby('s').auc.median().reindex(stA.index); diff = (oA - stA).values
    for rope in [0.01, 0.005]:
        for s in [0.5, 1.0]:
            a = bsr(diff, rope, s)
            rows.append(dict(budget=f'{pct}%', rope=rope, prior_s=s, P_worse=a[0], P_equal=a[1], P_better=a[2],
                             Pmax_worse=a[3], Pmax_equal=a[4], Pmax_better=a[5]))
    gap = stA - htA; loss = stA - oA; kept = 1 - loss / gap
    z = (0.5 * gap - loss).values; p = wilcoxon(z, alternative='greater').pvalue
    nirows.append(dict(budget=f'{pct}%', kept_med=kept.median(), kept_min=kept.min(), worst=kept.idxmin(),
                       streams_ge_50=f'{int((kept >= 0.5).sum())}/11', p=p))
R = pd.DataFrame(rows); N = pd.DataFrame(nirows)
ps = N.p.values; o = np.argsort(ps); adj = np.empty(3); run = 0
for k, j in enumerate(o): run = max(run, (3 - k) * ps[j]); adj[j] = min(1, run)
N['p_holm'] = adj
P('\n(1) Bayesian signed-rank with ROPE (mean posterior probabilities; Pmax_* = share of posterior samples where that region is largest)')
P(R.round(3).to_string(index=False))
P('\n(2) Fixed-fraction non-inferiority: share of the forest gain over one tree that ours keeps (H1: kept > 50%)')
P(N.round(4).to_string(index=False))
