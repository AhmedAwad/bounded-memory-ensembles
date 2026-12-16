#!/bin/bash
# run_list_fix.sh = run_list.sh with the fixed build (classes_fix2). Usage: run_list_fix.sh <name> <parallel>   reads ~/bme/<name>.list: "<tag> <arff> <limit> <method> <rule> [extra args]"
# One JVM per run, timeout per run, one status line per run with the real exit code, END marker at the end.
NAME=$1; P=$2; B=~/bme; cd $B; mkdir -p results/$NAME
J=$(command -v java || echo ~/revision/java-21-openjdk-amd64/bin/java)
ST=$B/$NAME.status; echo "START $NAME $(date -u +%FT%TZ) runs=$(grep -c . $NAME.list) parallel=$P" > $ST
one() {
  set -- $1; tag=$1; data=$2; lim=$3; m=$4; r=$5; tr=${6:-10}; sd=${7:-${SEED:-1009}}; ev=$(( lim / 200 > 250 ? lim / 200 : 250 ))
  O=""; for x in util lang util.concurrent io math text; do O="$O --add-opens java.base/java.$x=ALL-UNNAMED"; done
  timeout ${TL:-7200} nice $J -Xmx${XMX:-8g} $O -javaagent:$HOME/revision/sizeofag-1.0.4.jar -cp "$B/classes_fix2:$B/echo-1.0.0.jar" EvidenceTest \
    --data $HOME/revision/data/real/$data.arff --name $tag --limit $lim --method $m --rule $r --trees $tr --seed $sd --every $ev --out results/$NAME/$tag.csv > results/$NAME/$tag.out 2>&1
  echo "DONE $tag exit=$? $(date -u +%FT%TZ)" >> $ST
}
export -f one; export J B ST NAME
grep . $NAME.list | xargs -P $P -I{} bash -c 'one "{}"'
echo "END $NAME $(date -u +%FT%TZ) done=$(grep -c '^DONE' $ST) failed=$(grep '^DONE' $ST | grep -vc 'exit=0')" >> $ST
