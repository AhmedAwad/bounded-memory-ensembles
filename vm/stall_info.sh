cd ~/bme; f=$(find . -name "$1.csv" | head -1); o=${f%.csv}.out; echo "$f"
awk -F, 'NR==1||NR%5==0' "$f" | cut -d, -f6-11,15 | tail -15; tail -1 "$f" | cut -d, -f6-16
grep -v "^\s" "$o" | grep -v "^at " | cut -c1-400 | tail -12
grep "A_ARF" ~/bme/stalls.log; grep A_ARF ~/bme/results/grid_arf_amazon_s1009/*.status 2>/dev/null || find . -name "grid_arf_amazon_s1009.status" -exec cat {} \;
free -g | head -2; ps -eo etimes,rss,args | grep EvidenceTest | grep -v grep | sed 's/ -cp.*--name / /;s/ --.*//'
