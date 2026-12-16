cd ~/bme
echo "== running runs (elapsed)"; ps -eo pid,etimes,rss,args | grep "[E]videnceTest" | grep -v timeout | awk '{n="";for(i=1;i<=NF;i++)if($i=="--name")n=$(i+1); printf "%s %dmin rss=%dMB\n", n, $2/60, $3/1024}'
echo "== stages"; for s in grid_arf*_s2027 grid_arf*_s3061 grid_arf*_s4079 grid_arf*_s5099; do [ -f $s.status ] || continue; echo "$s done=$(grep -c ^DONE $s.status) failed=$(grep ^DONE $s.status | grep -vc 'exit=0') runs=$(grep -c . $s.list) $(grep -q ^END $s.status && echo ENDED)"; done
echo "== failed lines"; grep -h ^DONE grid_arf*_s{2027,3061,4079,5099}.status 2>/dev/null | grep -v exit=0
echo "== queue"; ps -eo pid,args | grep -E '[c]hain.sh|[r]un_list.sh|[v]m1_tail' | cut -c1-180
echo "== stalls"; tail -3 stalls.log 2>/dev/null
echo "== last csv progress"; for p in $(pgrep -f "EvidenceTest"); do o=$(tr '\0' ' ' < /proc/$p/cmdline | grep -o -- '--out [^ ]*' | cut -d' ' -f2); [ -n "$o" ] && echo "$(basename $o) rows=$(wc -l < $o) last_write=$(( ( $(date +%s) - $(stat -c %Y $o) ) / 60 ))min_ago"; done
echo "== machine"; uptime; free -g | head -2; df -h ~ | tail -1
