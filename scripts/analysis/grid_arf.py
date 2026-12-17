# ARF analysis (any seeds present). 2026-12-17: ours ONLY from the final-build stages grid_fix_arf_* (cc11; AUC and time). Earlier: AUC from the fixed-build stage when one exists (grid_rerun_fix_vm2, grid_arf_amazon_fix),
# else the grid stage (cc5/cc6 give identical results); learn time from timing_arf* when present. Runs without RESULT (killed/OOM) are listed.
# Output: checks/vm/grid_arf.txt, grid_arf_runs.csv
import glob, os, re
import pandas as pd, numpy as np
from scipy import stats
B = 'checks/vm/'
NAME = dict(A='AmazonEmployee', C='CreditCard', E='Electricity', G='GMSC', I='Insects', K='KDDCup', K2='Poker', N='Census',
            P='PAKDD', S='Spam', T='Twitter', V='Covertype')
PRIO = {'grid_rerun_fix_vm2': 3, 'grid_arf_amazon_fix': 3}  # fixed-build reruns win over the grid stage
def kv(line): return dict(x.split('=', 1) for x in line.split(',')[1:] if '=' in x)
R, T, FAIL = [], {}, []
for f in glob.glob(B + '*/results/*/*_ARF_*.out'):
    st = f.replace('\\', '/').split('/')[-4]
    if not (st.startswith('grid_arf') or st.startswith('grid_fix_arf') or st.startswith('timing_arf') or st == 'grid_rerun_fix_vm2') or 'failed' in st: continue
    txt = open(f, errors='ignore').read()
    L = {l.split(',')[0]: l for l in txt.splitlines() if re.match(r'^(RESULT|BOUNDAUDIT|STORE),', l)}
    tag = os.path.basename(f)[:-4]
    if 'RESULT' not in L:
        FAIL.append((st, tag, (txt.strip().splitlines() or ['(empty)'])[-1][:120])); continue
    p = L['RESULT'].split(','); r = kv(L['RESULT']); a = kv(L.get('BOUNDAUDIT', 'X')); s_ = kv(L.get('STORE', 'X'))
    if st.startswith('timing_arf'): T[tag] = (float(r['learn_s']), float(r['auc'])); continue
    mm = re.match(r'(\w+?)_ARF_(MOA|Bound|MoaLim|Cap|Fewer)(\d*)_s(\d+)', tag)
    csv = f[:-4] + '.csv'
    first = pd.read_csv(csv, nrows=1).bytes.iloc[0] if os.path.exists(csv) else np.nan
    R.append(dict(stage=st, prio=PRIO.get(st, 1), tag=tag, s=mm[1], method=mm[2], pct=int(mm[3]) if mm[3] else 100, seed=int(mm[4]),
                  budget=int(re.sub(r'\D', '', p[3]) or 0) * 1000, auc=float(r['auc']), gmean=float(r['gmean']), recall=float(r['recall']),
                  peakMB=float(r['peakMB']), learn_s=float(r['learn_s']), leaves=float(r['leaves']),
                  checks_over=int(a.get('true_over_budget', 0)), max_ratio=float(a.get('max_true_over_budget', 'nan')),
                  first_bytes=first, frozen=float(s_.get('frozen', 'nan')), woken=float(s_.get('woken', 'nan'))))
A = pd.DataFrame(R)
A = A[(A.method != 'Bound') | A.stage.str.startswith('grid_fix')]  # ours: final build (cc11) only; old Bound runs kept as record
d = A.sort_values('prio').drop_duplicates('tag', keep='last').copy()
tchk = [(t, v[1], d.set_index('tag').auc.get(t)) for t, v in T.items()]
T = {}  # timing_arf reran ours on the old build; ours' time now from the final-build runs
d['time_src'] = np.where(d.tag.isin(T.keys()), 'timing', 'grid')
d['learn_s'] = [T[t][0] if t in T else x for t, x in zip(d.tag, d.learn_s)]
d['over'] = d.checks_over > 0
# Fewer trees is not budget-controlled: "over" for it = peak above the budget
d.loc[d.method == 'Fewer', 'over'] = d.peakMB * 1e6 > d.budget
d.to_csv(B + 'grid_arf_runs.csv', index=False)
out = open(B + 'grid_arf.txt', 'w')
def P(*x): print(*x); print(*x, file=out)
pd.set_option('display.width', 250)
ORDER = ['Bound', 'MoaLim', 'Cap', 'Fewer']; LBL = dict(Bound='Ours', MoaLim='MOA limit', Cap='Leaf cap', Fewer='Fewer trees', MOA='Stock')
P('ARF runs used', len(d), '| seeds', sorted(d.seed.unique()), '| per stream:', d.groupby('s').size().to_dict())
P('runs without a result (excluded):'); [P('  ', *x) for x in sorted(FAIL)]
P('timing reruns:', len(T), '| AUC identical to the result used:', sum(abs(a - b) < 1e-9 for _, a, b in tchk if b is not None), 'of', len(tchk))
stock = d[d.method == 'MOA'].set_index(['s', 'seed'])
def ref(x, col): return stock[col].reindex(list(zip(x.s, x.seed))).values
d['t_ratio'] = d.learn_s.values / np.maximum(ref(d, 'learn_s'), 0.1)
d['gap'] = d.auc.values - ref(d, 'auc')
d['mem_frac'] = d.peakMB * 1e6 / d.budget.replace(0, np.nan)
d['mem_vs_stock'] = d.peakMB.values / ref(d, 'peakMB')
ns = d.s.nunique()

P(f'\n===== 1 FINAL TABLE ARF ({ns} streams x {d.seed.nunique()} seed(s)); AUC/G-mean mean over streams; AmazonEmployee has no stock (does not fit in 24 GB)')
rows = []
for pct in [100, 50, 25, 10]:
    for m in (['MOA'] if pct == 100 else ORDER):
        y = d[(d.method == m) & (d.pct == pct)]
        if y.empty: continue
        y11 = y[y.s != 'A']
        rows.append(dict(budget='stock' if pct == 100 else f'{pct}%', method=LBL[m], n=len(y), AUC=round(y.auc.mean(), 4), AUC_11=round(y11.auc.mean(), 4),
                         Gmean=round(y.gmean.mean(), 4), streams_over=f"{y.groupby('s').over.any().sum()}/{y.s.nunique()}",
                         mem_frac_med=round(y.mem_frac.median(), 3), mem_frac_max=round(y.mem_frac.max(), 3),
                         time_vs_stock_med=round(np.nanmedian(y.t_ratio), 2), learn_h=round(y.learn_s.sum() / 3600 / y.seed.nunique(), 2)))
P(pd.DataFrame(rows).to_string(index=False))
P('AUC_11 = without AmazonEmployee (comparable with stock).')

P('\n===== 2 SIGNIFICANCE (AUC, blocks = streams; with Stock: 11 streams, without: 12)')
Q05 = {2: 1.960, 3: 2.343, 4: 2.569, 5: 2.728}
def holm(ps):
    o = np.argsort(ps); m = len(ps); adj = np.empty(m); run = 0
    for i, ix in enumerate(o): run = max(run, (m - i) * ps[ix]); adj[ix] = min(1, run)
    return adj
sm = d.groupby(['s', 'method', 'pct']).auc.mean().reset_index()
st_auc = sm[sm.method == 'MOA'].set_index('s').auc
for pct in [50, 25, 10]:
    t = sm[sm.pct == pct].pivot(index='s', columns='method', values='auc')[ORDER]
    t5 = t.assign(MOA=st_auc).dropna()
    fr = stats.friedmanchisquare(*[t5[c] for c in t5]); rk = t5.rank(axis=1, ascending=False).mean()
    cd = Q05[5] * np.sqrt(5 * 6 / (6 * len(t5)))
    P(f'{pct}%: Friedman p={fr.pvalue:.4g} (n={len(t5)}); mean ranks ' + ', '.join(f'{LBL[c]} {rk[c]:.2f}' for c in rk.sort_values().index) + f'; CD={cd:.2f}')
    comps = ['MoaLim', 'Cap', 'Fewer', 'MOA']; ps = []
    for c in comps:
        tt = t5 if c == 'MOA' else t
        ps.append(stats.wilcoxon(tt['Bound'], tt[c], zero_method='zsplit').pvalue)
    adj = holm(np.array(ps))
    P('   ours vs: ' + '; '.join(f"{LBL[c]} {'+' if ((t5 if c=='MOA' else t)['Bound'] - (t5 if c=='MOA' else t)[c]).median() >= 0 else '-'}{abs(((t5 if c=='MOA' else t)['Bound'] - (t5 if c=='MOA' else t)[c]).median()):.4f} "
                             f"(W/L {int(((t5 if c=='MOA' else t)['Bound'] > (t5 if c=='MOA' else t)[c]).sum())}/{int(((t5 if c=='MOA' else t)['Bound'] < (t5 if c=='MOA' else t)[c]).sum())}, Holm p={a:.3f})" for c, a in zip(comps, adj)))

P('\n===== 3 WITHIN BUDGET: a run over its budget counts as failed (ranked last)')
for pct in [50, 25, 10]:
    y = d[d.pct == pct]
    t = y.pivot_table(index=['s', 'seed'], columns='method', values='auc')[ORDER]
    ov = y.pivot_table(index=['s', 'seed'], columns='method', values='over')[ORDER].astype(bool)
    sc = t.where(~ov, -1.0); rk = sc.rank(axis=1, ascending=False).mean(); win = sc.idxmax(axis=1).value_counts()
    P(f'{pct}%: failed ' + ', '.join(f'{LBL[c]} {int(ov[c].sum())}/{len(ov)}' for c in ORDER) + ' | mean rank ' + ', '.join(f'{LBL[c]} {rk[c]:.2f}' for c in ORDER)
      + ' | best in ' + ', '.join(f'{LBL[c]} {int(win.get(c, 0))}' for c in ORDER))

b = d[d.method == 'Bound'].dropna(subset=['first_bytes']); b = b.assign(pred=b.first_bytes > b.budget)
P(f'\n===== 4 FLOOR CHECK ({len(b)} runs of ours): first true-size check > budget vs ever over budget')
P(pd.crosstab(b.over, b.pred, rownames=['over'], colnames=['first>budget']).to_string())
if b.over.any(): P(b[b.over][['s', 'pct', 'seed', 'budget', 'first_bytes', 'max_ratio']].to_string(index=False))

P('\n===== 5 PER STREAM (seed median): AUC gap to stock, time / stock, peak / budget, peak MB')
for m in ORDER:
    o = d[d.method == m]
    g = o.groupby(['s', 'pct']).agg(gap=('gap', 'median'), time_x=('t_ratio', 'median'), peak_budget=('mem_frac', 'median'), peakMB=('peakMB', 'median'),
                                    over=('over', 'sum')).reset_index()
    g['stream'] = g.s.map(NAME); g = g.drop(columns='s').set_index(['stream', 'pct']).unstack('pct')
    P(f'\n{LBL[m]}'); P(g[['gap', 'time_x', 'peak_budget']].round(3).to_string())
P('\nStock per stream: AUC, peak MB, learn s'); P(stock.reset_index().assign(stream=lambda x: x.s.map(NAME))[['stream', 'seed', 'auc', 'gmean', 'peakMB', 'learn_s']].to_string(index=False))
P('\nAmazonEmployee (no stock):'); P(d[d.s == 'A'].sort_values(['method', 'pct'])[['method', 'pct', 'seed', 'auc', 'gmean', 'peakMB', 'budget', 'over', 'learn_s', 'time_src', 'stage']].to_string(index=False))
out.close()
