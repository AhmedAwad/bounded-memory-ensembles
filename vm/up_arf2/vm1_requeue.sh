#!/bin/bash
# VM1: drop seeds 3061/4079 from the queue; keep the running seed-2027 stage; then amazon 2027, seed 5099, amazon 5099.
cd ~/bme
echo "== before"; ps -eo pid,args | grep -E '[c]hain.sh|[r]un_list.sh' | cut -c1-200
CP=$(pgrep -f "bash chain.sh grid_arf_s2027")
[ -n "$CP" ] || { echo "NO CHAIN FOUND, nothing changed"; exit 1; }
RL=$(pgrep -f "run_list.sh grid_arf_s2027" | head -1)
[ -n "$RL" ] || { echo "NO RUN_LIST FOUND, nothing changed"; exit 1; }
kill $CP; sleep 2
cat > ~/bme/vm1_tail.sh <<EOT
#!/bin/bash
while kill -0 $RL 2>/dev/null; do sleep 60; done
bash ~/bme/chain.sh "grid_arf_amazon_s2027 1 24g 172800" "grid_arf_s5099 4 6g 86400" "grid_arf_amazon_s5099 1 24g 172800"
EOT
nohup bash ~/bme/vm1_tail.sh > ~/bme/vm1_tail.out 2>&1 &
sleep 3; echo "== after"; ps -eo pid,args | grep -E '[c]hain.sh|[r]un_list.sh|[v]m1_tail' | cut -c1-200
echo "java: $(ps -eo args | grep -c '[E]videnceTest')"; tail -1 grid_arf_s2027.status
