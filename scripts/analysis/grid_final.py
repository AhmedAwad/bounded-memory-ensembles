# Final OOB/UOB (5 seeds) + HT analysis, ours = fixed build only. Output: checks/vm/grid_final.txt, grid_final_runs.csv, grid_oldfix.csv
import glob, os, re, datetime as dt
import pandas as pd, numpy as np
from scipy import stats
B = 'checks/vm/'
CUT = dt.datetime(2026, 12, 13, 17, 28, 26, tzinfo=dt.timezone.utc)  # VM1 swap
NAME = dict(A='AmazonEmployee', C='CreditCard', E='Electricity', G='GMSC', I='Insects', K='KDDCup', K2='Poker', N='Census',
            P='PAKDD', S='Spam', T='Twitter', V='Covertype')
def kv(line): return dict(x.split('=', 1) for x in line.split(',')[1:] if '=' in x)
R = []
for f in glob.glob(B + 'grid_*/results/*/*.out'):
    stage = f.replace('\\', '/').split('/')[-2]
    if stage.startswith('grid_arf'): continue
    txt = open(f, errors='ignore').read()
    L = {l.split(',')[0]: l for l in txt.splitlines() if re.match(r'^(RESULT|BOUNDAUDIT|STORE),', l)}
    if 'RESULT' not in L: continue
    p = L['RESULT'].split(','); r = kv(L['RESULT']); a = kv(L.get('BOUNDAUDIT', 'X')); s_ = kv(L.get('STORE', 'X'))
    mm = re.match(r'(\w+?)_(OOB|UOB|HT)_(MOA|Bound|MoaLim|Cap|Fewer)(\d*)', p[1])
    meth = mm[3]
    mt = dt.datetime.fromtimestamp(os.path.getmtime(f), dt.timezone.utc)
    build = '' if meth != 'Bound' else ('fix' if stage == 'grid_rerun_fix' or mt >= CUT else 'old')
    csv = f[:-4] + '.csv'
    first = pd.read_csv(csv, nrows=1).bytes.iloc[0] if os.path.exists(csv) else np.nan
    R.append(dict(stage=stage, tag=p[1], s=mm[1], learner=mm[2], method=meth, pct=int(mm[4]) if mm[4] else 100,
                  seed=int(p[5]), budget=int(re.sub(r'\D', '', p[3]) or 0) * 1000, auc=float(r['auc']), gmean=float(r['gmean']),
                  peakMB=float(r['peakMB']), learn_s=float(r['learn_s']), checks_over=int(a.get('true_over_budget', 0)),
                  max_ratio=float(a.get('max_true_over_budget', 'nan')), first_bytes=first, build=build,
                  frozen=float(s_.get('frozen', 'nan')), woken=float(s_.get('woken', 'nan')), make_rooms=float(s_.get('make_rooms', 'nan'))))
A = pd.DataFrame(R)
old = A[A.build == 'old']; fix = A[A.build == 'fix']
d = pd.concat([A[A.method != 'Bound'], fix]).drop_duplicates(['tag', 'seed'], keep='last')
d['over'] = d.checks_over > 0
d['M'] = np.where(d.method == 'MOA', 'Stock', d.method)
d.to_csv(B + 'grid_final_runs.csv', index=False)
out = open(B + 'grid_final.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
pd.set_option('display.width', 250)
P('runs used', len(d), '| per learner/seed:'); P(d.groupby(['learner', 'seed']).size().unstack(fill_value=0).to_string())
missing = A[(A.method == 'Bound')].groupby(['learner', 'tag', 'seed']).build.apply(set)
P('Bound runs without a fixed-build result:', int(sum('fix' not in v for v in missing)))
ORDER = ['Bound', 'MoaLim', 'Cap', 'Fewer']; LBL = dict(Bound='Ours', MoaLim='MOA limit', Cap='Leaf cap', Fewer='Fewer trees', Stock='Stock')

# ---- 1/2 final tables
for L in ['OOB', 'UOB', 'HT']:
    x = d[d.learner == L]; st = x[x.method == 'MOA'].set_index(['s', 'seed'])
    x = x.assign(t_ratio=x.learn_s.values / np.maximum(st.learn_s.reindex(list(zip(x.s, x.seed))).values, 0.1),
                 mem_frac=x.peakMB * 1e6 / x.budget.replace(0, np.nan))
    P(f'\n===== 1/2 FINAL TABLE {L} (12 streams x {x.seed.nunique()} seed(s)); AUC/G-mean: mean over streams, +- SD over seeds of that mean')
    rows = []
    for pct in [100, 50, 25, 10]:
        for m in (['MOA'] if pct == 100 else ORDER):
            y = x[(x.method == m) & (x.pct == pct)]
            if y.empty: continue
            ps = y.groupby('seed')[['auc', 'gmean']].mean()
            rows.append(dict(budget='stock' if pct == 100 else f'{pct}%', method=LBL.get(m, 'Stock'),
                             AUC=f"{ps.auc.mean():.4f} +- {ps.auc.std() if len(ps) > 1 else 0:.4f}",
                             Gmean=f"{ps.gmean.mean():.4f} +- {ps.gmean.std() if len(ps) > 1 else 0:.4f}",
                             streams_over=f"{y.groupby('s').over.any().sum()}/12", runs_over=f"{y.over.sum()}/{len(y)}",
                             mem_frac_median=round(y.mem_frac.median(), 3), mem_frac_max=round(y.mem_frac.max(), 3),
                             time_vs_stock_median=round(y.t_ratio.median(), 2), total_learn_s=round(y.learn_s.sum() / y.seed.nunique(), 1)))
    P(pd.DataFrame(rows).to_string(index=False))

# ---- 3 old vs fix, run for run
k = ['tag', 'seed']
j = old.merge(fix, on=k, suffixes=('_old', '_fix'))
j['d_auc'] = j.auc_fix - j.auc_old; j['t_ratio'] = j.learn_s_fix / j.learn_s_old.clip(lower=0.1)
j.to_csv(B + 'grid_oldfix.csv', index=False)
P(f'\n===== 3 OLD vs FIXED build, same run (stream, budget, seed): {len(j)} pairs')
P('identical AUC:', int((j.d_auc.abs() < 1e-9).sum()), '| identical frozen count:', int((j.frozen_old == j.frozen_fix).sum()))
P(j.groupby('learner_old').agg(n=('d_auc', 'size'), mean_d_auc=('d_auc', 'mean'), min_d_auc=('d_auc', 'min'), max_d_auc=('d_auc', 'max'),
                              med_time_ratio=('t_ratio', 'median'), over_old=('checks_over_old', lambda v: (v > 0).sum()),
                              over_fix=('checks_over_fix', lambda v: (v > 0).sum()), frozen_old=('frozen_old', 'sum'), frozen_fix=('frozen_fix', 'sum'),
                              rooms_old=('make_rooms_old', 'sum'), rooms_fix=('make_rooms_fix', 'sum')).round(4).to_string())
P('largest AUC changes:'); P(j.reindex(j.d_auc.abs().sort_values(ascending=False).index)[['tag', 'seed', 'auc_old', 'auc_fix', 'd_auc', 'learn_s_old', 'learn_s_fix', 'frozen_old', 'frozen_fix']].head(8).round(4).to_string(index=False))
P('Wilcoxon fix vs old AUC: p =', round(stats.wilcoxon(j.auc_fix, j.auc_old, zero_method='zsplit').pvalue, 4))

# ---- 4 significance (streams as blocks; seed-mean per stream) + 5 within budget
Q05 = {2: 1.960, 3: 2.343, 4: 2.569, 5: 2.728, 6: 2.850}
def holm(ps):
    o = np.argsort(ps); m = len(ps); adj = np.empty(m); run = 0
    for i, ix in enumerate(o): run = max(run, (m - i) * ps[ix]); adj[ix] = min(1, run)
    return adj
for L in ['OOB', 'UOB', 'HT']:
    x = d[d.learner == L]; ORD = [m for m in ORDER if m in set(x.method)]
    sm = x.groupby(['s', 'method', 'pct']).agg(auc=('auc', 'mean'), over=('over', 'any')).reset_index()
    stock = sm[sm.method == 'MOA'].set_index('s').auc
    P(f'\n===== 4 SIGNIFICANCE {L} (blocks = 12 streams, AUC averaged over seeds)')
    for pct in [50, 25, 10]:
        t = sm[sm.pct == pct].pivot(index='s', columns='method', values='auc')[ORD]; t['Stock'] = stock
        fr = stats.friedmanchisquare(*[t[c] for c in t])
        rk = t.rank(axis=1, ascending=False).mean(); k_ = t.shape[1]; cd = Q05[k_] * np.sqrt(k_ * (k_ + 1) / (6 * len(t)))
        P(f'{pct}%: Friedman p={fr.pvalue:.4g}; mean ranks (1=best) ' + ', '.join(f'{LBL[c]} {rk[c]:.2f}' for c in rk.sort_values().index) + f'; Nemenyi CD={cd:.2f}')
        comps = [c for c in ORD if c != 'Bound'] + ['Stock']; ps = []
        for c in comps:
            ps.append(stats.wilcoxon(t['Bound'], t[c], zero_method='zsplit').pvalue)
        adj = holm(np.array(ps))
        P('   ours vs: ' + '; '.join(f"{LBL[c]} {'+' if (t['Bound'] - t[c]).median() >= 0 else '-'}{abs((t['Bound'] - t[c]).median()):.4f} (W/L {int((t['Bound'] > t[c]).sum())}/{int((t['Bound'] < t[c]).sum())}, Holm p={a:.3f})" for c, a in zip(comps, adj)))
    P(f'===== 5 WITHIN BUDGET {L}: a run over the budget counts as failed (AUC 0.5, ranked last); per stream x seed')
    for pct in [50, 25, 10]:
        y = x[x.pct == pct].copy(); y['vauc'] = np.where(y.over, 0.5, y.auc)
        t = y.pivot_table(index=['s', 'seed'], columns='method', values='vauc')[ORD]
        ov = y.pivot_table(index=['s', 'seed'], columns='method', values='over')[ORD].astype(bool)
        sc = t.where(~ov, -1.0)  # failures rank last
        rk = sc.rank(axis=1, ascending=False).mean(); fr = stats.friedmanchisquare(*[sc[c] for c in sc])
        win = sc.idxmax(axis=1).value_counts()
        P(f'{pct}%: valid-AUC mean ' + ', '.join(f'{LBL[c]} {t[c].mean():.4f}' for c in ORD) + ' | failed runs ' +
          ', '.join(f'{LBL[c]} {int(ov[c].sum())}/{len(ov)}' for c in ORD) + ' | mean rank ' + ', '.join(f'{LBL[c]} {rk[c]:.2f}' for c in ORD) +
          f' | best in ' + ', '.join(f'{LBL[c]} {int(win.get(c, 0))}' for c in ORD) + f' | Friedman p={fr.pvalue:.3g}')

# ---- 6 floor check
b = d[d.method == 'Bound'].dropna(subset=['first_bytes'])
b = b.assign(pred=b.first_bytes > b.budget)
P(f'\n===== 6 FLOOR CHECK (fixed build, {len(b)} runs of ours): first true-size check > budget vs ever over budget')
P(pd.crosstab(b.over, b.pred, rownames=['over'], colnames=['first>budget']).to_string())
P(b[b.over].groupby(['learner', 's', 'pct']).agg(budget_kB=('budget', lambda v: v.iloc[0] / 1000), first_kB=('first_bytes', lambda v: v.iloc[0] / 1000), seeds=('seed', 'nunique')).to_string())

# ---- 7 per stream: ours vs stock
P('\n===== 7 PER STREAM, ours (median over seeds): AUC gap to stock, time ratio to stock, peak/budget, freezes, wakes')
for L in ['OOB', 'UOB', 'HT']:
    x = d[d.learner == L]; st = x[x.method == 'MOA'].set_index(['s', 'seed'])
    o = x[x.method == 'Bound'].copy()
    o['gap'] = o.auc.values - st.auc.reindex(list(zip(o.s, o.seed))).values
    o['tr'] = o.learn_s.values / np.maximum(st.learn_s.reindex(list(zip(o.s, o.seed))).values, 0.1)
    o['mf'] = o.peakMB * 1e6 / o.budget
    o['stock_s'] = st.learn_s.reindex(list(zip(o.s, o.seed))).values
    g = o.groupby(['s', 'pct']).agg(gap=('gap', 'median'), time_x=('tr', 'median'), stock_s=('stock_s', 'median'), ours_s=('learn_s', 'median'),
                                    peak_budget=('mf', 'median'), frozen=('frozen', 'median'), woken=('woken', 'median'), over=('over', 'sum')).reset_index()
    g['stream'] = g.s.map(NAME); g = g.drop(columns='s').set_index(['stream', 'pct']).unstack('pct')
    P(f'\n{L}'); P(g[['gap', 'time_x', 'stock_s']].round(3).to_string()); P(g[['frozen', 'woken', 'over']].round(0).to_string())
out.close()
