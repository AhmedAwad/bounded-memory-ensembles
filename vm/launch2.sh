#!/bin/bash
cd ~/bme; nohup bash chain.sh "$@" > chain.out 2>&1 &
sleep 3; ls -t *.status | head -1 | xargs head -1
