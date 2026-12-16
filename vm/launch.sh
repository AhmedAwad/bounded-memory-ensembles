#!/bin/bash
# launch.sh <name> <parallel> <xmx>: start run_list detached
cd ~/bme; XMX=$3 nohup bash run_list.sh $1 $2 > $1.launch.log 2>&1 &
sleep 2; head -1 $1.status
