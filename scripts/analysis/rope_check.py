# Cross-check rope.py against baycomp 1.0.3 (SignedRankTest). x = ours, y = stock; baycomp's left = x - y < -rope? see below.
import numpy as np, pandas as pd, baycomp
from baycomp import SignedRankTest as S
d = pd.read_csv('checks/vm/grid_arf_runs.csv'); d = d[d.s != 'A']
stA = d[d.method == 'MOA'].groupby('s').auc.median()
out = open('checks/vm/rope_baycomp.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
P('baycomp', baycomp.__version__ if hasattr(baycomp, '__version__') else '1.0.3')
# orientation check on a toy case: x clearly larger than y
t = S.probs(np.array([.9]*8), np.array([.8]*8), rope=0.01, random_state=1); P('toy x>y probs (left, rope, right):', np.round(t, 3))
for pct, x in d[d.method == 'Bound'].groupby('pct'):
    oA = x.groupby('s').auc.median().reindex(stA.index).values; sA = stA.values
    for rope in [0.01, 0.005]:
        for pr in [0.5, 1.0]:
            smp = S.sample(oA, sA, rope=rope, prior=pr, nsamples=50000, random_state=1)
            mean = smp.mean(axis=0); win = np.bincount(np.argmax(smp, axis=1), minlength=3) / len(smp)
            P(f'{pct}% rope={rope} s={pr}: mean P(left,rope,right)={np.round(mean,3)}  share largest={np.round(win,3)}')
