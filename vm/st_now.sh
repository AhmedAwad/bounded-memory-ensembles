echo "== running"; ps -eo pid,etimes,args | grep "[E]videnceTest" | grep -v timeout | awk '{for(i=1;i<=NF;i++){if($i=="--name")n=$(i+1)}; print $2"s", n}'
echo "== waiters"; ps -eo args | grep -E "[c]hain.sh|[g]o_timing|[d]eploy_wake|[g]o_vm1_arf" | cut -c1-160
echo "== status"; for s in ~/bme/grid_*.status ~/bme/timing_*.status; do [ -f "$s" ] || continue; echo "$(basename $s): $(tail -n 1 $s | cut -c1-150)"; done 2>/dev/null | tail -6
free -g | head -2
