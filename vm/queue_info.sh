ps -eo args | grep "[c]hain.sh" | cut -c1-200
ls ~/bme/*.list | xargs -n1 basename | tr "\n" " "; echo
