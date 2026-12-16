#!/bin/bash
cd ~/bme/results/$1; for f in *.out; do r=$(grep -o 'RESULT,[^,]*\|learn_s=[0-9.]*' $f | tr '\n' ' '); [ -n "$r" ] && echo "$r"; done | sed 's/RESULT,//' | sort -t= -k2 -rn | head -${2:-40}
