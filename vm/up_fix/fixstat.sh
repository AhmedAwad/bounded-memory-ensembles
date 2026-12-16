#!/bin/bash
cd ~/bme; echo "skipped: $(grep -c skipped skipped_bound.log 2>/dev/null) last: $(tail -1 skipped_bound.log 2>/dev/null)"
echo "skip2 alive: $(pgrep -f 'bash skip2.sh' | wc -l) fix_after alive: $(pgrep -f 'bash fix_after.sh' | wc -l)"
grep -h "exit=" grid_arf_s4079.status grid_arf_s5099.status 2>/dev/null | grep -v "exit=0" | tail -5
