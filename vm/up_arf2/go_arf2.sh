#!/bin/bash
# ARF seeds 3061 and 4079 moved from VM1 to VM2 (user 2026-12-15). Build cc6.
cd ~/bme
echo "classes sha: $(cd classes_mgr && find . -name "*.class" | sort | xargs cat | sha256sum | cut -c1-16)"
echo "CR: $(cat grid_arf_s3061.list grid_arf_s4079.list grid_arf_amazon_s3061.list grid_arf_amazon_s4079.list | grep -c $'\r')"
for s in grid_arf_s3061 grid_arf_amazon_s3061 grid_arf_s4079 grid_arf_amazon_s4079; do [ -f $s.status ] && echo "EXISTS $s.status"; echo "$s runs=$(grep -c . $s.list)"; done
nohup bash chain.sh "grid_arf_s3061 8 6g 86400" "grid_arf_amazon_s3061 2 24g 172800" "grid_arf_s4079 8 6g 86400" "grid_arf_amazon_s4079 2 24g 172800" > arf2_chain.out 2>&1 &
sleep 120; head -1 grid_arf_s3061.status; grep -c "^DONE" grid_arf_s3061.status; grep "^DONE" grid_arf_s3061.status | grep -v "exit=0"; echo "java: $(ps -eo args | grep -c '[E]videnceTest')"; free -g | head -2
