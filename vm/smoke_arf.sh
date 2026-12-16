cd ~/bme; tail -n +2 grid_arf_s2027.status | head -6; for t in E_ARF_MOA_s2027 E_ARF_Bound50_s2027; do grep -h RESULT results/grid_arf_s2027/$t.out 2>/dev/null | cut -d, -f2,9-13; done
