#!/bin/bash
# timing reruns of ours only (build cc6, results identical to cc5); same parallelism as the original stages
cd ~/bme
rm -rf classes_new; mkdir classes_new; tar xzf classes_cc6.tgz -C classes_new --strip-components=1
[ -d classes_cc5 ] || mv classes_mgr classes_cc5; rm -rf classes_mgr; mv classes_new classes_mgr; date -u +%FT%TZ > wake_fix_time.txt
echo "cc6 sha $(sha256sum classes_cc6.tgz | cut -c1-16); lists: $(wc -l timing_ht.list timing_bag.list timing_bag_amazon.list | tail -1)"
bash ~/bme/launch2.sh "timing_ht 2 4g 43200" "timing_bag 6 4g 86400" "timing_bag_amazon 2 12g 172800"
