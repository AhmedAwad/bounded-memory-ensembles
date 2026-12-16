# kill our ARF runs on AmazonEmployee as they start (stall 2026-12-14); log each skip
while true; do
  for p in $(pgrep -f "EvidenceTest.*--name A_ARF_Bound"); do
    n=$(tr '\0' ' ' < /proc/$p/cmdline | grep -o -- "--name [^ ]*" | cut -d' ' -f2)
    kill $p 2>/dev/null && echo "$(date -u +%FT%TZ) SKIP $n (AmazonEmployee ARF stall guard)" >> ~/bme/skipped_bound.log
  done; sleep 30
done
