#!/bin/bash
# vm1_unqueue.sh: remove the queued fixed-build chain (fix_after.sh waiter) from VM1; it moves to VM2 (user 2026-12-17). Running stages untouched.
cd ~/bme
for p in $(pgrep -f "bash fix_after.sh"); do echo "fix_after pid=$p: $(tr '\0' ' ' < /proc/$p/cmdline | cut -c1-200)"; kill $p && echo "killed $p"; done
sleep 2
echo "fix_after left: $(pgrep -fc 'fix_after.sh')  chain_fix: $(pgrep -fc 'chain_fix.sh')  vm1_tail: $(pgrep -fc 'vm1_tail.sh')  java: $(pgrep -c java)"
echo "$(date -u +%FT%TZ) fix chain removed from VM1 (moved to VM2)" >> chain.log
tail -3 grid_arf_amazon_s5099.status
