#!/bin/bash
# skip_bound.sh: while the ARF chain runs, stop every run of ours (--rule Bound...) in the grid_arf stages as soon as it starts,
# except those named in ~/bme/skip_keep.txt. Logs each skipped run to ~/bme/skipped_bound.log. Ends when the chain ends.
cd ~/bme
while ! grep -q "CHAIN END" chain.log 2>/dev/null || pgrep -f "results/grid_arf_" >/dev/null; do
  for p in $(pgrep -f "EvidenceTest.*--rule Bound.*results/grid_arf_"); do
    n=$(tr '\0' ' ' < /proc/$p/cmdline 2>/dev/null | grep -o -- '--name [^ ]*' | cut -d' ' -f2); [ -z "$n" ] && continue
    grep -qx "$n" skip_keep.txt 2>/dev/null && continue
    kill $p 2>/dev/null && echo "$(date -u +%FT%TZ) skipped $n" >> skipped_bound.log
  done
  sleep 10
done
echo "$(date -u +%FT%TZ) skipper end" >> skipped_bound.log
