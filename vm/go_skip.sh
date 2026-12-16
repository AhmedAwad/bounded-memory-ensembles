#!/bin/bash
cd ~/bme; nohup bash skip_bound.sh > /dev/null 2>&1 &
sleep 15; cat skipped_bound.log; bash prog.sh | tail -12
