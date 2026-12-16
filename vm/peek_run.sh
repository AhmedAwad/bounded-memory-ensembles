#!/bin/bash
cd ~/bme/results/$1; f=$2
echo "== out"; grep -v "^DBG" $f.out | cut -c1-300 | tail -8
echo "== csv (n, bytes, trees, nodes, leaves, learn_ms)"; awk -F, 'NR>1{print $6,$7,$8,$9,$10,$15,$16}' $f.csv | awk 'NR%10==1' | tail -25; tail -1 $f.csv
p=$(pgrep -f "name $f "); [ -n "$p" ] && echo "running pid $p elapsed $(ps -o etimes= -p $p)s cpu $(ps -o pcpu= -p $p)%"
