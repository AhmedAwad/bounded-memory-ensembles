#!/bin/bash
# after grid_arf_amazon_fix ends: timing reruns of our 15 ARF seed-1009 runs done with cc5 (same parallelism as grid_arf_s1009)
cd ~/bme
nohup bash -c "until grep -q '^END' grid_arf_amazon_fix.status 2>/dev/null; do sleep 10; done; bash chain.sh 'timing_arf 8 6g 86400'" > timing_wait.out 2>&1 &
echo "waiter $!; $(grep -c . timing_arf.list) runs queued; classes sha now: $(cd classes_mgr && find . -name '*.class' | sort | xargs cat | sha256sum | cut -c1-16)"
