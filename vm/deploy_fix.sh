#!/bin/bash
# deploy_fix.sh <parallel> <xmx>: swap in the batch-freeing build, stop runs of ours started with the old build, list every run of ours
# done with the old build, and queue them (grid_rerun_fix) to start after the current chain ends.
cd ~/bme; TS=$(date -u +%FT%TZ); n0=$(cat chain.log 2>/dev/null | grep -c "CHAIN END")
rm -rf classes_new; mkdir classes_new; tar xzf classes_fix.tgz -C classes_new --strip-components=1
mv classes_mgr classes_old_beforefix; mv classes_new classes_mgr; echo "$TS" > fix_time.txt
pkill -f skip_bound.sh; sleep 1
for p in $(pgrep -f "EvidenceTest.*--rule Bound"); do kill $p; done; sleep 5
: > grid_rerun_fix.list
for s in grid_*.status; do L=${s%.status}.list; [ -f "$L" ] || continue; [ "$L" = grid_rerun_fix.list ] && continue
  grep '^DONE ' $s | awk '{print $2}' | grep '_Bound' | while read t; do grep "^$t " $L; done >> grid_rerun_fix.list; done
echo "swap at $TS; rerun list: $(grep -c . grid_rerun_fix.list) runs"
nohup bash -c "while [ \$(cat chain.log 2>/dev/null | grep -c 'CHAIN END') -le $n0 ]; do sleep 60; done; bash chain.sh 'grid_rerun_fix $1 $2 86400'" > rerun_wait.out 2>&1 &
