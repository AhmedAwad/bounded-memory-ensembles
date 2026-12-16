#!/bin/bash
# skip2.sh <stage> <stage>: until both stages have END, stop every run of ours (--rule Bound) of the old build in results/grid_arf_*
# as soon as it starts, except names in ~/bme/skip_keep.txt (ours already running when the skipper started). Log: ~/bme/skipped_bound.log
cd ~/bme
while ! { grep -q '^END' $1.status 2>/dev/null && grep -q '^END' $2.status 2>/dev/null; }; do
  for p in $(pgrep -f "EvidenceTest.*--rule Bound.*results/grid_arf_"); do
    n=$(tr '\0' ' ' < /proc/$p/cmdline 2>/dev/null | grep -o -- '--name [^ ]*' | cut -d' ' -f2); [ -z "$n" ] && continue
    grep -qx "$n" skip_keep.txt 2>/dev/null && continue
    kill $p 2>/dev/null && echo "$(date -u +%FT%TZ) skipped $n" >> skipped_bound.log
  done
  sleep 10
done
echo "$(date -u +%FT%TZ) skipper end ($1 $2)" >> skipped_bound.log
