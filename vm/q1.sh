bash ~/bme/st_now.sh
echo "== arf stages"
for s in ~/bme/grid_arf*.status; do echo "$(basename $s) done=$(grep -c ^DONE $s) failed=$(grep ^DONE $s | grep -vc 'exit=0') end=$(grep -c ^END $s)"; done
echo "== chain args"; ps -eo args | grep -E '[c]hain.sh|[l]aunch' | cut -c1-400
ls ~/bme/vm/grid/*.list ~/bme/*.list 2>/dev/null | grep arf
for f in ~/bme/grid_arf*.list ~/bme/vm/grid/grid_arf*.list; do [ -f $f ] && echo "$f $(wc -l < $f)"; done
