#!/bin/bash
# Read-only: status, java count, per-run last result line.
cd ~/bme; for s in *.status; do echo "== $s"; head -1 $s; echo "done=$(grep -c '^DONE' $s) failed=$(grep '^DONE' $s | grep -vc 'exit=0') $(grep '^END' $s)"; done
echo "java=$(pgrep -c java)"; uptime | sed 's/.*load/load/'
