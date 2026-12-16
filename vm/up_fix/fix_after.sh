#!/bin/bash
# fix_after.sh <pid> "<spec>" ...: wait until the current chain process <pid> has ended, then run the fixed-build chain
while kill -0 $1 2>/dev/null; do sleep 60; done; shift
echo "$(date -u +%FT%TZ) fix chain start: $*" >> ~/bme/chain.log
bash ~/bme/chain_fix.sh "$@"
