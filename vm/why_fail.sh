cd ~/bme; f=$(find . -name "$1.out" | head -1); echo "$f"; grep -v "^ " "$f" | tail -8
ps -eo etimes,args | grep EvidenceTest | grep -v grep | sed 's/.*Xmx\([0-9a-z]*\).*--name \([A-Za-z0-9_]*\).*/\1 \2/' 
ps -eo etimes,args | grep EvidenceTest | grep -v grep | awk '{print $1}'
