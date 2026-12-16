pkill -f "bme/skip_amz"; nohup bash ~/bme/skip_amz.sh > /dev/null 2>&1 &
sleep 1; echo guard=$(pgrep -f "bme/skip_amz" | head -1); bash ~/bme/ps_amz.sh | head -3
