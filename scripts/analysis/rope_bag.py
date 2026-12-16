# Same two tests as rope.py / rope_check.py, for OOB, UOB (5 seeds) and HT (1 seed), 12 streams (stock fits on all).
# (1) Bayesian signed-rank with ROPE (baycomp 1.0.3), x = ours, y = stock, per-stream seed medians. baycomp "right" = ours worse.
# (2) Effect retention (only on streams where the reference gains >= 0.01 = the ROPE over the baseline; others excluded and listed): ours keeps >= 50% of the reference's gain over a baseline. OOB/UOB: gain of the stock ensemble over
#     a single Hoeffding tree (stock HT). HT: gain of stock HT over chance (AUC 0.5). One-sided Wilcoxon, Holm over 3 budgets.
import numpy as np, pandas as pd
from baycomp import SignedRankTest as S
from scipy.stats import wilcoxon
g = pd.read_csv('checks/vm/grid_final_runs_timed.csv'); g['s'] = g.tag.str.split('_').str[0]
htA = g[(g.learner == 'HT') & (g.method == 'MOA')].groupby('s').auc.median()
out = open('checks/vm/rope_bag.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
def holm(ps):
    o = np.argsort(ps); a = np.empty(len(ps)); r = 0
    for k, j in enumerate(o): r = max(r, (len(ps) - k) * ps[j]); a[j] = min(1, r)
    return a
A = pd.read_csv('checks/vm/grid_arf_runs.csv'); A['learner'] = 'ARF'; A = A[A.s != 'A']
g = pd.concat([g, A], ignore_index=True)
for L in ['ARF', 'OOB', 'UOB', 'HT']:
    x = g[g.learner == L]; stA = x[x.method == 'MOA'].groupby('s').auc.median()
    base = htA.reindex(stA.index) if L != 'HT' else pd.Series(0.5, index=stA.index)
    P(f'\n===== {L}: seeds {sorted(x.seed.unique())}, streams {len(stA)}; retention baseline = {"stock HT" if L != "HT" else "chance (0.5)"}')
    rows, ni = [], []
    for pct, y in x[x.method == 'Bound'].groupby('pct'):
        oA = y.groupby('s').auc.median().reindex(stA.index)
        for rope in [0.01, 0.005]:
            smp = S.sample(oA.values, stA.values, rope=rope, prior=0.5, nsamples=50000, random_state=1)
            m = smp.mean(axis=0); w = np.bincount(np.argmax(smp, axis=1), minlength=3) / len(smp)
            rows.append(dict(budget=f'{pct}%', rope=rope, P_worse=m[2], P_equal=m[1], P_better=m[0], largest_equal=w[1], largest_worse=w[2]))
        gap = stA - base; ex = gap[gap < 0.01]; gap = gap[gap >= 0.01]; loss = (stA - oA)[gap.index]; kept = 1 - loss / gap
        p = wilcoxon((0.5 * gap - loss).values, alternative='greater').pvalue
        bad = kept[kept < 0.5]
        ni.append(dict(budget=f'{pct}%', loss_med=loss.median(), gap_med=gap.median(), kept_med=kept.median(),
                       ge50=f'{int((kept >= 0.5).sum())}/{len(kept)}', excluded=','.join(ex.index), below=', '.join(f'{k}:{v:.2f}' for k, v in bad.items()), p=p))
    N = pd.DataFrame(ni); N['p_holm'] = holm(N.p.values)
    P('(1) ROPE'); P(pd.DataFrame(rows).round(3).to_string(index=False))
    P('(2) Retention >= 50%'); P(N.round(4).to_string(index=False))
