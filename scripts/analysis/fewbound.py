import re, glob, os, numpy as np, pandas as pd
from scipy.stats import wilcoxon
def kv(line): return dict(x.split('=', 1) for x in line.split(',')[1:] if '=' in x)
rows = []
for f in glob.glob('checks/vm/fewbound_*/results/*/*.out'):
    L = {l.split(',')[0]: l for l in open(f, errors='ignore').read().splitlines() if re.match(r'^(RESULT|BOUNDAUDIT),', l)}
    if 'RESULT' not in L: print('NO RESULT', f); continue
    p = L['RESULT'].split(','); r = kv(L['RESULT']); a = kv(L.get('BOUNDAUDIT', 'X'))
    if p[2] == 'ARF' and 'fewbound_fix' not in f.replace('\\', '/'): continue  # ARF FewBound: final build (cc11) only
    tag = p[1]; pct = int(re.search(r'FewBound(\d+)', tag).group(1))
    rows.append(dict(tag=tag, s=tag.split('_')[0], learner=p[2], method='FewBound', pct=pct, seed=int(p[5]), trees=int(p[4]),
                     auc=float(r['auc']), gmean=float(r['gmean']), peakMB=float(r['peakMB']), learn_s=float(r['learn_s']),
                     true_over=int(a.get('true_over_budget', -1)), max_ratio=float(a.get('max_true_over_budget', 'nan'))))
fb = pd.DataFrame(rows)
A = pd.read_csv('checks/vm/grid_arf_runs.csv'); A['learner'] = 'ARF'
B = pd.read_csv('checks/vm/grid_final_runs_timed.csv')
g = pd.concat([A, B], ignore_index=True); g = g[g.seed == 1009].copy(); g['s'] = g.tag.str.split('_').str[0]
g['over'] = g.over.astype(str) == 'True'
g.loc[g.method == 'Fewer', 'over'] = g.peakMB * 1e6 > g.budget
key = ['learner', 's', 'pct']
fe = g[g.method == 'Fewer'].set_index(key); bo = g[g.method == 'Bound'].set_index(key)
st = g[g.method == 'MOA'].set_index(['learner', 's'])
fb = fb.set_index(key)
budget = fe.budget.reindex(fb.index); fb['budget'] = budget.values
fb['over'] = fb.true_over > 0
for c in ['auc', 'gmean', 'peakMB', 'learn_s', 'over']:
    fb['few_' + c] = fe[c].reindex(fb.index).values; fb['bnd_' + c] = bo[c].reindex(fb.index).values
sidx = list(zip(fb.index.get_level_values(0), fb.index.get_level_values(1)))
for c in ['auc', 'gmean', 'learn_s']: fb['stk_' + c] = st[c].reindex(sidx).values
fb = fb.reset_index()
out = open('checks/vm/fewbound.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
P('runs', len(fb), 'true_over_budget>0:', int((fb.true_over > 0).sum()), 'max peak/budget', round((fb.peakMB * 1e6 / fb.budget).max(), 3))
P('\n== Per learner x budget (seed 1009): medians over streams; FB = 10 trees+ours (same tree count as Fewer), Few = fewer trees alone, Bnd = ours full size')
res = []
for (l, pct), x in fb.groupby(['learner', 'pct']):
    y = x.dropna(subset=['few_auc'])
    def w(a, b):
        d = (a - b).values; d = d[d != 0]
        return wilcoxon(d).pvalue if len(d) >= 5 else np.nan
    res.append(dict(learner=l, pct=pct, n=len(y), trees=int(x.trees.median()),
        few_over=f"{int(y.few_over.sum())}/{len(y)}", fb_over=f"{int(x.over.sum())}/{len(x)}", bnd_over=f"{int(y.bnd_over.sum())}/{len(y)}",
        auc_fb=x.auc.median(), auc_few=y.few_auc.median(), auc_bnd=y.bnd_auc.median(),
        dAUC_fb_few=(y.auc - y.few_auc).median(), p_fb_few=w(y.auc, y.few_auc),
        dAUC_fb_bnd=(y.auc - y.bnd_auc).median(), p_fb_bnd=w(y.auc, y.bnd_auc),
        g_fb=x.gmean.median(), g_few=y.few_gmean.median(), g_bnd=y.bnd_gmean.median(),
        dAUC_fb_stock=(y.auc - y.stk_auc).median(),
        t_fb_stock=(y.learn_s / y.stk_learn_s).median(), t_few_stock=(y.few_learn_s / y.stk_learn_s).median(), t_bnd_stock=(y.bnd_learn_s / y.stk_learn_s).median(),
        fb_wins_auc=f"{int((y.auc > y.bnd_auc).sum())}/{len(y)}"))
R = pd.DataFrame(res)
pd.set_option('display.width', 250)
P(R[['learner', 'pct', 'n', 'trees', 'few_over', 'fb_over', 'bnd_over']].to_string(index=False))
P(R[['learner', 'pct', 'auc_fb', 'auc_few', 'auc_bnd', 'dAUC_fb_few', 'p_fb_few', 'dAUC_fb_bnd', 'p_fb_bnd', 'fb_wins_auc', 'dAUC_fb_stock']].round(4).to_string(index=False))
P(R[['learner', 'pct', 'g_fb', 'g_few', 'g_bnd', 't_fb_stock', 't_few_stock', 't_bnd_stock']].round(3).to_string(index=False))
P('\n== Per run')
P(fb[['learner', 's', 'pct', 'trees', 'auc', 'few_auc', 'bnd_auc', 'gmean', 'few_gmean', 'bnd_gmean', 'peakMB', 'few_peakMB', 'budget', 'few_over', 'learn_s', 'few_learn_s', 'bnd_learn_s']].sort_values(['learner', 's', 'pct']).round(4).to_string(index=False))
fb.to_csv('checks/vm/fewbound_runs.csv', index=False)
