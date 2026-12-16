#!/bin/bash
# chain.sh "<name> <parallel> <xmx> <timeout_s>" ... : run lists one after another (detached via launch2.sh)
for spec in "$@"; do set -- $spec; XMX=$3 TL=$4 bash ~/bme/run_list.sh $1 $2; done
echo "CHAIN END $(date -u +%FT%TZ)" >> ~/bme/chain.log
