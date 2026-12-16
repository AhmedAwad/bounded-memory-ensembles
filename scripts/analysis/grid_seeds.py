# Grid analysis across seeds: reads every downloaded run (checks/vm/grid_*/results/*/*.out)
# Writes checks/vm/grid_runs.csv and prints seed-stability tables.
import glob, os, re, datetime as dt
import pandas as pd, numpy as np
B = 'checks/vm/'
FIX = {'VM1': dt.datetime(2026, 12, 13, 17, 28, 26, tzinfo=dt.timezone.utc),
       'VM2': dt.datetime(2026, 12, 13, 17, 29, 24, tzinfo=dt.timezone.utc)}
R = []
for f in glob.glob(B + 'grid_*/results/*/*.out'):
    stage = f.replace('\\', '/').split('/')[-2]
    txt = open(f, errors='ignore').read()
    m = re.search(r'^RESULT,(.*)$', txt, re.M)
    if not m: continue
    p = m[1].split(','); kv = dict(x.split('=') for x in p[5:] if '=' in x)
    tag = p[0]; mm = re.match(r'(\w+?)_(ARF|OOB|UOB|HT)_(MOA|Bound|MoaLim|Cap|Fewer)(\d*)', tag)
    a = re.search(r'^BOUNDAUDIT,(.*)$', txt, re.M); ad = dict(x.split('=') for x in a[1].split(',')) if a else {}
    vm = 'VM2' if 'arf' in stage else 'VM1'
    mt = dt.datetime.fromtimestamp(os.path.getmtime(f), dt.timezone.utc)
    meth = mm[3]
    R.append(dict(stage=stage, tag=tag, s=mm[1], learner=mm[2], method=meth, pct=int(mm[4]) if mm[4] else 100,
                  members=int(p[3]), seed=int(p[4]), budget_kB=int(re.sub(r"\D", "", p[2]) or 0),
                  auc=float(kv['auc']), gmean=float(kv['gmean']), peakMB=float(kv['peakMB']), learn_s=float(kv['learn_s']),
                  checks_over=int(ad.get('true_over_budget', 0)), max_ratio=float(ad.get('max_true_over_budget', np.nan)),
                  build=('old' if meth == 'Bound' and mt < FIX[vm] else 'fix' if meth == 'Bound' else '')))
d = pd.DataFrame(R).drop_duplicates('tag', keep='last')
d.to_csv(B + 'grid_runs.csv', index=False)
pd.set_option('display.width', 250)
print('runs', len(d)); print(d.groupby(['learner', 'seed']).size().unstack(fill_value=0))
print(d[d.method == 'Bound'].groupby(['learner', 'seed', 'build']).size().unstack(fill_value=0))
d['over'] = d.checks_over > 0
d['M'] = d.method + d.pct.astype(str).where(d.method != 'MOA', '')

for L in ['OOB', 'UOB']:
    x = d[d.learner == L]
    full = x.groupby('seed').s.nunique(); seeds = [s for s in full.index if full[s] == 12]
    x = x[x.seed.isin(seeds)]
    print(f'\n===== {L}: seeds with all 12 streams: {seeds}')
    for col, fmt in [('auc', '{:.4f}'), ('over', '{:.0f}')]:
        agg = 'mean' if col == 'auc' else 'sum'
        t = x.pivot_table(index='M', columns='seed', values=col, aggfunc=agg)
        if col == 'auc': t['sd_seed'] = t[seeds].std(axis=1); t['range'] = t[seeds].max(axis=1) - t[seeds].min(axis=1)
        print(f'\n{L} {col} ({agg} over 12 streams) per seed'); print(t.round(4).to_string())
    # gap to stock per stream, then SD across seeds per stream
    st = x[x.method == 'MOA'].set_index(['s', 'seed']).auc
    x = x.assign(gap=x.auc - x.set_index(['s', 'seed']).index.map(st))
    g = x[x.method != 'MOA'].groupby(['M', 's']).gap.agg(['mean', 'std']).groupby('M').agg(mean_gap=('mean', 'mean'), mean_sd_gap=('std', 'mean'), max_sd_gap=('std', 'max'))
    print(f'\n{L}: AUC gap to stock MOA per stream (mean over streams/seeds) and its SD across seeds'); print(g.round(4).to_string())
    sd_st = x[x.method == 'MOA'].groupby('s').auc.std()
    print(f'{L}: stock MOA AUC SD across seeds per stream: mean {sd_st.mean():.4f}, max {sd_st.max():.4f} ({sd_st.idxmax()})')
    # ranking stability: per seed, ours vs each rival mean AUC
    for pct in [50, 25, 10]:
        y = x[x.pct == pct].pivot_table(index='seed', columns='method', values='auc', aggfunc='mean')
        print(f'{L} {pct}% best method per seed:', dict(y.idxmax(axis=1)), '| ours rank per seed:', dict(y.rank(axis=1, ascending=False)['Bound'].astype(int)))
    # memory: stock peak across seeds vs budget basis
    mo = x[x.method == 'MOA'].groupby('s').peakMB.agg(['mean', 'min', 'max'])
    b = x[(x.method == 'Bound') & (x.pct == 50)].groupby('s').budget_kB.first() * 2 / 1000
    mo['probe_MB'] = b; mo['grid/probe'] = mo['mean'] / b; mo['cv_%'] = 100 * x[x.method == 'MOA'].groupby('s').peakMB.std() / mo['mean']
    print(f'\n{L}: stock MOA peak (MB) across seeds vs the probe peak used for the budget'); print(mo.round(3).to_string())
    pk = x[x.method != 'MOA'].assign(frac=lambda z: z.peakMB * 1000 / z.budget_kB).groupby('M').frac.agg(['median', 'max'])
    print(f'{L}: reported peak / budget'); print(pk.round(3).to_string())
    # time
    t0 = x[x.method == 'MOA'].set_index(['s', 'seed']).learn_s
    x = x.assign(tr=x.learn_s / np.maximum(np.asarray(x.set_index(["s", "seed"]).index.map(t0), float), 0.1))
    tt = x.pivot_table(index='M', columns='seed', values='learn_s', aggfunc='sum')
    tt['median_ratio_to_stock'] = x.groupby('M').tr.median(); tt['cv_%'] = 100 * tt[seeds].std(axis=1) / tt[seeds].mean(axis=1)
    print(f'\n{L}: total learn_s over 12 streams per seed; median ratio to stock'); print(tt.round(2).to_string())
    # old vs fix build for ours
    ob = x[x.method == 'Bound'].groupby(['pct', 'build']).agg(auc=('auc', 'mean'), over=('over', 'sum'), n=('auc', 'size'), learn_s=('learn_s', 'sum'))
    print(f'{L}: ours by build'); print(ob.round(4).to_string())

# per-stream seed spread for ours vs stock (OOB/UOB), worst cases
x = d[d.learner.isin(['OOB', 'UOB']) & d.method.isin(['MOA', 'Bound'])]
sp = x.groupby(['learner', 's', 'M']).auc.agg(['mean', 'std', 'min', 'max']).reset_index()
print('\nLargest seed SD of AUC (OOB/UOB, stock and ours)'); print(sp.sort_values('std', ascending=False).head(12).round(4).to_string(index=False))
