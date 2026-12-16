# Estimate the effect of charging refused observers (~63 B each) on the Bound runs, from existing outputs only.
import glob, re, os, pandas as pd, numpy as np
rows = []
for f in glob.glob('checks/vm/grid_*/results/*/*.out'):
    st = f.replace('\\', '/').split('/')[2]
    if 'rerun_fix' in st or 'grid_ht' in st: continue
    t = open(f, encoding='utf-8', errors='ignore').read()
    m = re.search(r'^RESULT,([^,]+),([^,]+),([^,]+),.*?auc=([0-9.]+)', t, re.M)
    s = re.search(r'^STORE,bounded=true,budget=(\d+).*?refused_leaves=(\d+)', t, re.M)
    a = re.search(r'max_true_over_budget=([0-9.]+),max_true_minus_ledger=(-?\d+)', t)
    if not (m and s): continue
    tag, learner, rule, auc = m.group(1), m.group(2), m.group(3), float(m.group(4))
    pct = re.search(r'Bound(\d+)_', tag)
    rows.append(dict(stage=st, tag=tag, stream=tag.split('_')[0], learner=learner, pct=int(pct.group(1)) if pct else None,
        seed=tag.split('_s')[-1], budget=int(s.group(1)), refused=int(s.group(2)), auc=auc,
        true_max=float(a.group(1)) if a else np.nan, gap=int(a.group(2)) if a else np.nan))
d = pd.DataFrame(rows).dropna(subset=['pct']); d = d[d.tag.str.contains('_Bound')]
d['leak_ub'] = d.refused * 63 / d.budget            # all refused observers alive at once (upper bound)
d['gap_frac'] = d.gap.clip(lower=0) / d.budget        # measured true - ledger at the audit maximum
print(len(d), 'Bound runs'); print(d.groupby(['learner', 'pct'])[['refused', 'leak_ub', 'gap_frac', 'true_max']].agg(['median', 'max']).round(3).to_string())
# AUC slope per (stream, learner, seed) between budgets, per unit of budget fraction
g = d.pivot_table(index=['stream', 'learner', 'seed'], columns='pct', values='auc')
sl = pd.DataFrame({'s10_25': (g[25] - g[10]) / 0.15, 's25_50': (g[50] - g[25]) / 0.25})
d = d.join(sl, on=['stream', 'learner', 'seed'])
d['slope'] = np.where(d.pct == 50, d.s25_50, d.s10_25)
# charging the leak shrinks the usable budget by at most gap_frac (measured) of the budget = gap_frac * pct/100 of the free size
d['dauc'] = -d.slope.clip(lower=0) * d.gap_frac * d.pct / 100
print(d.groupby(['learner', 'pct']).dauc.agg(['median', 'min', lambda x: (x < -0.001).sum(), 'count']).round(4).to_string())
print('worst runs:'); print(d.nsmallest(6, 'dauc')[['tag', 'refused', 'gap_frac', 'true_max', 'slope', 'dauc']].round(4).to_string())
d.to_csv('checks/vm/leak_est.csv', index=False)
