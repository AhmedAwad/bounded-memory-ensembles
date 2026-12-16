#!/bin/bash
# chain_fix.sh "<name> <parallel> <xmx> <timeout_s>" ... : like chain.sh, with the fixed build (run_list_fix.sh)
for spec in "$@"; do set -- $spec; XMX=$3 TL=$4 bash ~/bme/run_list_fix.sh $1 $2; done
echo "CHAIN END fix $(date -u +%FT%TZ)" >> ~/bme/chain.log
