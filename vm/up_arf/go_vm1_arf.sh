#!/bin/bash
# ARF seeds 2027-5099 on VM1 (build cc6). 4 parallel on 8 vCPU = same per-CPU load as VM2 (8 on 16). AmazonEmployee 1 at a time, 24 GB;
# stock ARF on AmazonEmployee left out (ran out of memory at 24 GB on VM2; VM1 has 30 GB).
cd ~/bme; echo "classes: $(ls -d classes_mgr) sha-cc6 $(sha256sum classes_cc6.tgz | cut -c1-16)"
bash ~/bme/launch2.sh "grid_arf_s2027 4 6g 86400" "grid_arf_amazon_s2027 1 24g 172800" "grid_arf_s3061 4 6g 86400" "grid_arf_amazon_s3061 1 24g 172800" "grid_arf_s4079 4 6g 86400" "grid_arf_amazon_s4079 1 24g 172800" "grid_arf_s5099 4 6g 86400" "grid_arf_amazon_s5099 1 24g 172800"
