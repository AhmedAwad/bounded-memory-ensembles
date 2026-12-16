#!/bin/bash
# vm_state.sh: (1) stall guard for runs of ours: a running --rule Bound run whose csv has not advanced for 30 min is stopped and logged
# to ~/bme/stalls.log (it gets exit=143 in its stage status); (2) prints STALL lines, ENDED stage names, and IDLE when no chain,
# no rerun waiter and no java are left.
cd ~/bme
for p in $(pgrep -f "EvidenceTest.*--rule Bound"); do
  a=$(tr '\0' ' ' < /proc/$p/cmdline 2>/dev/null); n=$(echo "$a" | grep -o -- '--name [^ ]*' | cut -d' ' -f2); o=$(echo "$a" | grep -o -- '--out [^ ]*' | cut -d' ' -f2)
  [ -z "$n" ] && continue; e=$(ps -o etimes= -p $p | tr -d ' '); [ "${e:-0}" -lt 1800 ] && continue
  if [ -z "$(find "$o" -mmin -30 2>/dev/null)" ]; then
    kill $p && echo "$(date -u +%FT%TZ) STALL $n elapsed=${e}s last_row=$(tail -1 "$o" | cut -d, -f6)" | tee -a stalls.log; fi
done
for s in grid_*.status timing_*.status fewbound_*.status; do [ -f "$s" ] || continue; grep -q '^END' $s && echo "ENDED ${s%.status}"; done
if ! pgrep -f "chain.sh|chain_fix|fix_after|CHAIN END|vm1_tail" >/dev/null && ! pgrep java >/dev/null; then echo IDLE; fi
