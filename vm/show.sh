#!/bin/bash
# show.sh <name>: status plus each run's result lines
cd ~/bme; cat $1.status; for f in results/$1/*.out; do echo "-- $(basename $f .out)"; grep -o 'RESULT.*\|BOUNDAUDIT.*\|Exception.*' $f; done
