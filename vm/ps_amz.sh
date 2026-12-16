ps -eo pid,etimes,args | grep "[E]videnceTest" | grep -v timeout | awk '{for(i=1;i<=NF;i++){if($i=="--name")n=$(i+1)}; print $1, $2, n}'
find ~/bme -name "grid_arf_amazon_s1009.list" | head -1 | xargs cat
cat ~/bme/skip_bound.sh 2>/dev/null | head -30
