#!/bin/bash
cd ~/bme; ps -eo pid,etimes,args | grep -E "chain|vm1_tail|skip|fix_after" | grep -v grep | cut -c1-200
echo "java ours running:"; for p in $(pgrep -f "EvidenceTest.*--rule Bound"); do tr '\0' ' ' < /proc/$p/cmdline | grep -o -- '--name [^ ]*\|--out [^ ]*' | tr '\n' ' '; echo; done
free -g | head -2; ls up_fix 2>/dev/null | head -2
