#!/bin/bash
# pack.sh <name>: bundle results + status into ~/bme/dl/<name>.tgz and print its sha256
cd ~/bme; mkdir -p dl; nice tar czf dl/$1.tgz results/$1 $1.status; sha256sum dl/$1.tgz | cut -d' ' -f1
