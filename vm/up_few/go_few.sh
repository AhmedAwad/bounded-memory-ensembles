#!/bin/bash
# fewer trees + ours (FewBound), seed 1009: main list then ARF AmazonEmployee
cd ~/bme
echo "classes sha: $(cd classes_mgr && find . -name "*.class" | sort | xargs cat | sha256sum | cut -c1-16)"
echo "CR: $(cat fewbound_s1009.list fewbound_arf_amazon_s1009.list | grep -c $'\r')  runs: $(grep -c . fewbound_s1009.list) + $(grep -c . fewbound_arf_amazon_s1009.list)"
nohup bash chain.sh "fewbound_s1009 8 6g 86400" "fewbound_arf_amazon_s1009 2 16g 172800" > fewbound_chain.out 2>&1 &
sleep 120; head -1 fewbound_s1009.status; grep -c "^DONE" fewbound_s1009.status; grep "^DONE" fewbound_s1009.status | grep -v "exit=0"; ps -eo args | grep -c "[E]videnceTest.*FewBound"
