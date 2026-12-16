#!/bin/bash
cd ~/bme; date -u +%H:%M
for s in grid_*.status timing_*.status fewbound_*.status; do [ -f "$s" ] || continue; echo "$s done=$(grep -c ^DONE $s) failed=$(grep ^DONE $s | grep -vc exit=0) $(grep -o 'runs=[0-9]*' $s) $(grep -q ^END $s && echo ENDED)"; done
echo java=$(pgrep -c java); uptime | sed 's/.*load/load/'; free -g | sed -n 2p
echo "running (elapsed s, name):"
for p in $(pgrep -f EvidenceTest); do echo " $(ps -o etimes= -p $p | tr -d ' ') $(tr '\0' ' ' < /proc/$p/cmdline | grep -o -- '--name [^ ]*' | cut -d' ' -f2)"; done | sort -rn
