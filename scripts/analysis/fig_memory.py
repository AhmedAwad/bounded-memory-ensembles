# Figure draft: true model size / budget over the stream, ARF on Electricity, seed 1009, budgets 50/25/10%.
# Ours from the final-build stage (grid_fix_arf_vm2, cc11), the rest from grid_arf_s1009. bytes = true size at each checkpoint (every 250).
import glob, pandas as pd, matplotlib.pyplot as plt, matplotlib as mpl
mpl.rcParams.update({'font.size': 8, 'axes.spines.top': False, 'axes.spines.right': False, 'axes.linewidth': .6,
                     'xtick.major.width': .6, 'ytick.major.width': .6, 'pdf.fonttype': 42})
B = 'checks/vm/'; S = 'E'; SEED = 1009; YMAX = 2.0
def run(stage, tag): return pd.read_csv(glob.glob(f'{B}{stage}/results/*/{tag}.csv')[0])
budget = {10: 2.291e6, 25: 5.727e6, 50: 11.455e6}
M = [('MOA', 'Stock (no limit)', '#8c8c8c', '-'), ('MoaLim', 'MOA limit', '#f47230', '--'), ('Cap', 'Leaf cap', '#00b894', '-.'),
     ('Fewer', 'Fewer trees (10/25/50)', '#6a4ce2', ':'), ('Bound', 'Ours', '#257de0', '-')]
fig, axs = plt.subplots(1, 3, figsize=(7.0, 2.5), sharey=True)
for ax, pct in zip(axs, [50, 25, 10]):
    ax.axhspan(1, YMAX, color='#f6f6f6', zorder=0); ax.axhline(1, color='#1f1f1f', lw=.8, zorder=1)
    for m, lab, c, ls in M:
        tag = f'{S}_ARF_{m}_s{SEED}' if m == 'MOA' else f'{S}_ARF_{m}{pct}_s{SEED}'
        d = run('grid_fix_arf_vm2' if m == 'Bound' else f'grid_arf_s{SEED}', tag)
        r = d.bytes / budget[pct]
        if m == 'MOA':
            ax.text(45.5, YMAX * .97, f'stock: up to {r.max():.0f}x the budget', ha='right', va='top', fontsize=6.8, color='#5c5c5c')
            r = r.clip(upper=YMAX)
        ax.plot(d.n / 1000, r, color=c, ls=ls, lw=1.9 if m == 'Bound' else 1.1, label=lab, zorder=3 if m == 'Bound' else 2)
    ax.set_title(f'{pct}% budget ({budget[pct]/1e6:.1f} MB)', fontsize=8.5, loc='left')
    ax.set_ylim(0, YMAX); ax.set_xlim(0, 46); ax.set_xlabel('instances seen (thousands)')
axs[0].set_ylabel('true size / budget')
h, l = axs[0].get_legend_handles_labels()
fig.legend(h, l, loc='lower center', ncol=5, frameon=False, fontsize=7.5, bbox_to_anchor=(.5, -.02))
fig.tight_layout(rect=(0, .08, 1, 1))
fig.savefig('figures/memory_over_stream_elec.pdf', bbox_inches='tight'); fig.savefig('figures/memory_over_stream_elec.png', dpi=200, bbox_inches='tight')
