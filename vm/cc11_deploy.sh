#!/bin/bash
# cc11_deploy.sh: smoke-test the cc11 jar against classes_fix2 (cc10) on Elec, then point run_list_fix.sh at the jar. Nothing running is touched.
cd ~/bme; J=$(command -v java || ls ~/revision/java-21-openjdk-amd64/bin/java ~/revision/*/bin/java /usr/lib/jvm/*/bin/java 2>/dev/null | head -1); echo "java: $J"; echo "jar sha256 $(sha256sum bme-cc11.jar | cut -c1-16)"
for s in grid_fix_arf_s5099 grid_fix_arf_amazon_s5099 grid_fix_arf_vm2 fewbound_fix_arf grid_fix_arf_amazon_vm2 fewbound_fix_arf_amazon; do [ -f $s.status ] && { echo "ABORT: $s already started"; exit 1; }; done
O=""; for x in util lang util.concurrent io math text; do O="$O --add-opens java.base/java.$x=ALL-UNNAMED"; done
mkdir -p cc11smoke; ok=1
for spec in "OOB Bound297 10" "ARF Bound1000 100"; do set -- $spec
  nice $J -Xmx2g $O -javaagent:$HOME/revision/sizeofag-1.0.4.jar -cp "$HOME/bme/classes_fix2:$HOME/bme/echo-1.0.0.jar" EvidenceTest --data $HOME/revision/data/real/Elec.arff --name s --limit 4000 --method $1 --rule $2 --trees $3 --seed 1009 --every 250 --out cc11smoke/$1_old.csv --votes cc11smoke/$1_old.votes > cc11smoke/$1_old.out 2>&1; e1=$?
  nice $J -Xmx2g $O -javaagent:$HOME/revision/sizeofag-1.0.4.jar -cp "$HOME/bme/bme-cc11.jar" moa.tasks.RunnerBoundedMemory --data $HOME/revision/data/real/Elec.arff --name s --limit 4000 --method $1 --rule $2 --trees $3 --seed 1009 --every 250 --out cc11smoke/$1_new.csv --votes cc11smoke/$1_new.votes > cc11smoke/$1_new.out 2>&1; e2=$?
  v=$(cmp -s cc11smoke/$1_old.votes cc11smoke/$1_new.votes && echo SAME || echo DIFF)
  r=$( [ "$(grep ^RESULT cc11smoke/$1_old.out | sed 's/,learn_s=[0-9.]*//')" = "$(grep ^RESULT cc11smoke/$1_new.out | sed 's/,learn_s=[0-9.]*//')" ] && grep -q ^RESULT cc11smoke/$1_new.out && echo SAME || echo DIFF)
  echo "smoke $1 $2: exit old=$e1 new=$e2 votes=$v result=$r"; [ $e1 = 0 ] && [ $e2 = 0 ] && [ $v = SAME ] && [ $r = SAME ] || ok=0
done
[ $ok = 1 ] || { echo "ABORT: smoke failed, run_list_fix.sh unchanged"; exit 1; }
cp -n run_list_fix.sh run_list_fix.sh.cc10
sed -i 's#-cp "$B/classes_fix2:$B/echo-1.0.0.jar" EvidenceTest#-cp "$B/bme-cc11.jar" moa.tasks.RunnerBoundedMemory#; s#(classes_fix2)#(cc11 jar bme-cc11.jar; was classes_fix2, see run_list_fix.sh.cc10)#' run_list_fix.sh
grep -c 'bme-cc11.jar" moa.tasks.RunnerBoundedMemory' run_list_fix.sh | sed 's/^/switched lines: /'
echo "$(date -u +%FT%TZ) run_list_fix.sh switched to bme-cc11.jar (cc11, O(V) categorical split scoring; identical results to cc10)" >> chain.log
