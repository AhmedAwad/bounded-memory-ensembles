cd ~/revision
sha256sum echo-1.0.0.jar 2>/dev/null | cut -c1-16
ls sizeofag-1.0.4.jar
ls data/real/ | tr '\n' ' '; echo
nproc; free -g | head -2
J=$(command -v java || echo ~/revision/java-21-openjdk-amd64/bin/java); echo "java=$J"; $J -version 2>&1 | head -1
df -h ~ | tail -1
ps aux | grep -c "[j]ava "
