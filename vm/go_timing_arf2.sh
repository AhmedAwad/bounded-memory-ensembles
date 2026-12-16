cd ~/bme
mv timing_arf.status timing_arf_failed_crlf.status
mv results/timing_arf results/timing_arf_failed_crlf
rm -f dl/timing_arf.tgz
echo "CR in list: $(grep -c $'\r' timing_arf.list)  runs: $(grep -c . timing_arf.list)"
echo "classes sha: $(cd classes_mgr && find . -name '*.class' | sort | xargs cat | sha256sum | cut -c1-16)"
nohup bash chain.sh 'timing_arf 8 6g 86400' > timing_rerun.out 2>&1 &
sleep 90; tail -3 timing_arf.status; ps -eo args | grep -c "[E]videnceTest.*timing" 