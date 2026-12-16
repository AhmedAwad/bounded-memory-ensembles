#!/bin/bash
# deploy_wake.sh: swap in build cc6 (wake fix; results identical to cc5), stop the AmazonEmployee skip guard, and queue
# A_ARF_Bound50_s1009 (killed by the stall guard) as stage grid_arf_amazon_fix after grid_rerun_fix ends. Runs of ours not yet started use cc6.
cd ~/bme; TS=$(date -u +%FT%TZ)
rm -rf classes_new; mkdir classes_new; tar xzf classes_cc6.tgz -C classes_new --strip-components=1
mv classes_mgr classes_cc5; mv classes_new classes_mgr; echo "$TS" > wake_fix_time.txt
pkill -f "bme/skip_amz"
grep "^A_ARF_Bound50_s1009 " $(find ~/bme -name grid_arf_amazon_s1009.list | head -1) > grid_arf_amazon_fix.list
echo "swap at $TS; queued: $(cat grid_arf_amazon_fix.list)"
nohup bash -c "until grep -q '^END' grid_rerun_fix.status 2>/dev/null; do sleep 10; done; bash chain.sh 'grid_arf_amazon_fix 1 24g 172800'" > amz_fix_wait.out 2>&1 &
sleep 1; echo "guard: $(pgrep -f bme/skip_amz | wc -l) running; waiter pid $!"; ls -d classes_*
