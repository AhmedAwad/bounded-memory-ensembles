#!/bin/bash
# vm2_s5099.sh: run VM1's seed-5099 fixed-build chain on VM2 (moved 2026-12-17, user approved). Same cc11 jar and run_list_fix.sh as VM2's other fix stages.
cd ~/bme
for f in grid_fix_arf_s5099.list grid_fix_arf_amazon_s5099.list run_list_fix.sh chain_fix.sh bme-cc11.jar; do [ -f $f ] || { echo "MISSING $f"; exit 1; }; done
for s in grid_fix_arf_s5099 grid_fix_arf_amazon_s5099; do [ -f $s.status ] && { echo "ABORT: $s.status exists"; exit 1; }; done
echo "jar sha: $(sha256sum bme-cc11.jar | cut -c1-16)"
grep -c 'bme-cc11.jar.*RunnerBoundedMemory' run_list_fix.sh | sed 's/^/run_list_fix uses cc11 lines: /'
echo "lists: $(grep -c . grid_fix_arf_s5099.list) + $(grep -c . grid_fix_arf_amazon_s5099.list) runs; seeds: $(cat grid_fix_arf_s5099.list grid_fix_arf_amazon_s5099.list | awk '{print $NF}' | sort -u | tr '\n' ' ')"
echo "$(date -u +%FT%TZ) fix chain start (moved from VM1): grid_fix_arf_s5099 8 6g, grid_fix_arf_amazon_s5099 2 24g" >> chain.log
nohup bash chain_fix.sh "grid_fix_arf_s5099 8 6g 86400" "grid_fix_arf_amazon_s5099 2 24g 172800" > chain_fix_s5099.out 2>&1 &
sleep 20
echo "chain_fix: $(pgrep -fc chain_fix.sh)  java: $(pgrep -c java)"; cat grid_fix_arf_s5099.status
