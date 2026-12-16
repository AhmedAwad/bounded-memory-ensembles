#!/bin/bash
# setup_fix.sh <vm1|vm2>: unpack the fixed build, smoke-test it, start the skipper, queue the fixed chain after the current one
cd ~/bme; set -e
cp up_fix/*.list up_fix/run_list_fix.sh up_fix/chain_fix.sh up_fix/skip2.sh up_fix/fix_after.sh up_fix/classes_fix2.tgz .
cp up_fix/vm_state.sh vm_state.sh.new && sed -i 's/\r$//' vm_state.sh.new && mv vm_state.sh.new vm_state.sh
mkdir -p classes_fix2 && tar xzf classes_fix2.tgz -C classes_fix2
echo "classes_fix2 sha: $(cd classes_fix2 && find . -name '*.class' | sort | xargs cat | sha256sum | cut -c1-16)"
for f in run_list_fix.sh chain_fix.sh skip2.sh fix_after.sh; do sed -i 's/\r$//' $f; done; sed -i 's/\r$//' *fix*.list
set +e
# smoke: 2,000 instances of Twitter, ARF, ours at 10%, fixed build
J=$(command -v java || echo ~/revision/java-21-openjdk-amd64/bin/java); O=""; for x in util lang util.concurrent io math text; do O="$O --add-opens java.base/java.$x=ALL-UNNAMED"; done
mkdir -p smoke_fix; timeout 600 nice $J -Xmx2g $O -javaagent:$HOME/revision/sizeofag-1.0.4.jar -cp "classes_fix2:echo-1.0.0.jar" EvidenceTest --data $HOME/revision/data/real/twitter.arff --name smoke_fix --limit 2000 --method ARF --rule Bound5670 --trees 100 --seed 1009 --every 250 --out smoke_fix/smoke.csv > smoke_fix/smoke.out 2>&1
echo "smoke exit=$? $(grep -o 'auc=[0-9.]*' smoke_fix/smoke.out) $(grep -o 'detector_charged=[0-9]*,detector_row_bytes=[0-9]*' smoke_fix/smoke.out) $(grep -o 'true_over_budget=[0-9]*' smoke_fix/smoke.out)"
if [ $1 = vm1 ]; then S1=grid_arf_s5099; S2=grid_arf_amazon_s5099; W=$(pgrep -f "bash .*vm1_tail.sh" | head -1)
  SPECS=("grid_fix_arf_s5099 4 6g 86400" "grid_fix_arf_amazon_s5099 1 24g 172800")
else S1=grid_arf_s4079; S2=grid_arf_amazon_s4079; W=$(pgrep -f "^bash (.*/)?chain.sh" | head -1)
  SPECS=("grid_fix_arf_vm2 8 6g 86400" "fewbound_fix_arf 8 6g 86400" "grid_fix_arf_amazon_vm2 2 24g 172800" "fewbound_fix_arf_amazon 2 16g 172800"); fi
# ours already running: keep
: > skip_keep.txt; for p in $(pgrep -f "EvidenceTest.*--rule Bound.*results/grid_arf_"); do tr '\0' ' ' < /proc/$p/cmdline | grep -o -- '--name [^ ]*' | cut -d' ' -f2 >> skip_keep.txt; done
echo "keep: $(tr '\n' ' ' < skip_keep.txt)"
nohup bash skip2.sh $S1 $S2 > /dev/null 2>&1 &
echo "waiting on chain pid=$W ($(tr '\0' ' ' < /proc/$W/cmdline | cut -c1-80))"
[ -n "$W" ] && nohup bash fix_after.sh $W "${SPECS[@]}" > fix_after.out 2>&1 &
sleep 3; echo "skipper: $(pgrep -fc 'skip2.sh')  fix_after: $(pgrep -fc 'fix_after.sh')"
