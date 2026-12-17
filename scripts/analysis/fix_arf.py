# ARF fixed-build runs (grid_fix_* = ours Bound, fewbound_fix_* = FewBound; cc11 jar) vs the same settings of the old build (cc6)
# and vs the rivals/stock of the grid stages (unchanged builds). Run from the repo root. Output: checks/vm/fix_arf.txt, fix_arf_runs.csv
import glob, os, re, numpy as np, pandas as pd
B = 'checks/vm/'
NAME = dict(A='AmazonEmployee', C='CreditCard', E='Electricity', G='GMSC', I='Insects', K='KDDCup', K2='Poker', N='Census',
            P='PAKDD', S='Spam', T='Twitter', V='Covertype')
def kv(line): return dict(x.split('=', 1) for x in line.split(',')[1:] if '=' in x)
R, FAIL = [], []
for f in glob.glob(B + '*/results/*/*_ARF_*.out'):
    st = f.replace('\\', '/').split('/')[-4]
    fix = st.startswith('grid_fix') or st.startswith('fewbound_fix')
    old = (st.startswith('grid_arf') and 'fix' not in st) or st in ('fewbound_s1009', 'fewbound_arf_amazon_s1009')
    if not (fix or old): continue
    txt = open(f, errors='ignore').read()
    L = {l.split(',')[0]: l for l in txt.splitlines() if re.match(r'^(RESULT|BOUNDAUDIT|STORE),', l)}
    tag = os.path.basename(f)[:-4]
    m = re.match(r'(\w+?)_ARF_(MOA|Bound|MoaLim|Cap|Fewer|FewBound)(\d*)_s(\d+)', tag)
    if 'RESULT' not in L:
        if fix or m[2] != 'Bound': FAIL.append((st, tag))
        continue
    p = L['RESULT'].split(','); r = kv(L['RESULT']); a = kv(L.get('BOUNDAUDIT', 'X')); s_ = kv(L.get('STORE', 'X'))
    R.append(dict(build='fix' if fix else 'old', stage=st, tag=tag, s=m[1], method=m[2], pct=int(m[3]) if m[3] else 100, seed=int(m[4]),
                  budget=int(re.sub(r'\D', '', p[3]) or 0) * 1000, auc=float(r['auc']), gmean=float(r['gmean']), peakMB=float(r['peakMB']),
                  learn_s=float(r['learn_s']), leaves=float(r['leaves']), checks=int(a.get('checks', 0)),
                  over_n=int(a.get('true_over_budget', 0)), max_ratio=float(a.get('max_true_over_budget', 'nan')),
                  gap_max=float(a.get('max_true_minus_ledger', 'nan')), max_committed=float(s_.get('max_committed', 'nan'))))
d = pd.DataFrame(R)
d.to_csv(B + 'fix_arf_runs.csv', index=False)
out = open(B + 'fix_arf.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
pd.set_option('display.width', 250); pd.set_option('display.max_rows', 500)
fx = d[d.build == 'fix']; ol = d[d.build == 'old']
P('fixed-build runs:', len(fx), '| by method/seed:', fx.groupby(['method', 'seed']).size().to_dict())
P('runs without RESULT (fix stages, and old non-Bound):', FAIL if FAIL else 'none')

P('\n===== 1 BOUND: ours over budget in the true-size audits (fixed build)')
for meth in ['Bound', 'FewBound']:
    y = fx[fx.method == meth]
    P(f'{meth}: runs {len(y)}, runs with any audit over {int((y.over_n > 0).sum())}, audits over {y.over_n.sum()}/{y.checks.sum()}, '
      f'max true/budget {y.max_ratio.max():.3f}, max true-ledger {y.gap_max.max():,.0f} B, max ledger/budget {(y.max_committed / y.budget).max():.3f}')
    if (y.over_n > 0).any(): P(y[y.over_n > 0][['tag', 'budget', 'over_n', 'checks', 'max_ratio', 'gap_max']].to_string(index=False))

P('\n===== 2 FIXED vs OLD BUILD, same setting (stream, method, budget, seed)')
k = ['s', 'method', 'pct', 'seed']
j = fx.merge(ol, on=k, suffixes=('', '_old'))
j['dAUC'] = j.auc - j.auc_old; j['dG'] = j.gmean - j.gmean_old; j['t_x'] = j.learn_s / j.learn_s_old
P(f'pairs {len(j)} (of {len(fx)} fixed runs; old Bound runs of seeds 4079/AmazonEmployee partly skipped or failed)')
for meth in ['Bound', 'FewBound']:
    y = j[j.method == meth]
    if y.empty: continue
    P(f'{meth}: dAUC median {y.dAUC.median():+.4f} mean {y.dAUC.mean():+.4f} range {y.dAUC.min():+.4f}..{y.dAUC.max():+.4f}; |dAUC|>.01: {int((y.dAUC.abs() > .01).sum())}; '
      f'dG-mean median {y.dG.median():+.4f} range {y.dG.min():+.4f}..{y.dG.max():+.4f}; old runs over budget {int((y.over_n_old > 0).sum())} -> fixed {int((y.over_n > 0).sum())}; '
      f'time fixed/old median {y.t_x.median():.2f}')
    big = y[y.dAUC.abs() > .01]
    if len(big): P(big[['s', 'pct', 'seed', 'auc_old', 'auc', 'dAUC']].to_string(index=False))
P('\nper stream (Bound, median over seeds and budgets): dAUC, time fixed/old')
P(j[j.method == 'Bound'].groupby('s').agg(dAUC=('dAUC', 'median'), t_x=('t_x', 'median'), n=('dAUC', 'size')).rename(index=NAME).round(4).to_string())

P('\n===== 3 FIXED OURS vs RIVALS and STOCK (seeds with fixed runs; rivals/stock from the grid stages)')
seeds = sorted(fx[fx.method == 'Bound'].seed.unique())
g = pd.concat([fx[fx.method == 'Bound'], ol[ol.method.isin(['MOA', 'MoaLim', 'Cap', 'Fewer']) & ol.seed.isin(seeds)]])
g['over'] = g.over_n > 0
g.loc[g.method == 'Fewer', 'over'] = g.peakMB * 1e6 > g.budget
stock = g[g.method == 'MOA'].set_index(['s', 'seed'])
g['gap'] = g.auc.values - stock.auc.reindex(list(zip(g.s, g.seed))).values
g['t_ratio'] = g.learn_s.values / stock.learn_s.reindex(list(zip(g.s, g.seed))).values
rows = []
for pct in [50, 25, 10]:
    for meth in ['Bound', 'MoaLim', 'Cap', 'Fewer']:
        y = g[(g.method == meth) & (g.pct == pct)]
        if y.empty: continue
        y11 = y[y.s != 'A']
        rows.append(dict(budget=f'{pct}%', method=meth, runs=len(y), AUC_11=round(y11.auc.mean(), 4), gap_to_stock_med=round(y11.gap.median(), 4),
                         Gmean_11=round(y11.gmean.mean(), 4), runs_over=f'{int(y.over.sum())}/{len(y)}', streams_over=f"{y.groupby('s').over.any().sum()}/{y.s.nunique()}",
                         time_vs_stock_med=round(np.nanmedian(y11.t_ratio), 2)))
y = g[g.method == 'MOA']
P(f'stock: runs {len(y)}, AUC_11 {y[y.s != "A"].auc.mean():.4f}')
P(pd.DataFrame(rows).to_string(index=False))
P('AUC_11, gap and time without AmazonEmployee (no stock ARF fits there). Rival runs missing for a seed are simply absent.')

P('\n===== 4 AmazonEmployee, ours fixed (median over seeds) vs rivals (grid stages)')
a = pd.concat([fx[fx.s == 'A'], ol[(ol.s == 'A') & ol.method.isin(['MoaLim', 'Cap', 'Fewer'])]])
a['over'] = a.over_n > 0
a.loc[a.method == 'Fewer', 'over'] = a.peakMB * 1e6 > a.budget
P(a.groupby(['method', 'pct']).agg(runs=('auc', 'size'), auc=('auc', 'median'), gmean=('gmean', 'median'), peakMB=('peakMB', 'median'),
                                    budgetMB=('budget', lambda x: x.median() / 1e6), over=('over', 'sum'), learn_s=('learn_s', 'median')).round(3).to_string())
out.close()
