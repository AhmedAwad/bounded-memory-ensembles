# One check of both VMs: health line per VM; when a batch has ENDed, save its full results locally (once).
$G = "C:\Users\Ahmed Awad\gcloud\google-cloud-sdk\bin\gcloud.cmd"; $L = "C:\Work\BUiD\bounded-memory-ensembles\checks\vm"
New-Item -ItemType Directory -Force $L | Out-Null
foreach ($p in @(@('instance-20261124-045102','rivals_short'),@('instance-revision-real2','rivals_amazon'))) { $V=$p[0]; $N=$p[1]
  $h = & $G compute ssh $V --zone us-central1-b --tunnel-through-iap --command 'bash ~/bme/health.sh' 2>$null
  $line = ($h | Select-String "done=|java=") -join ' | '
  "$(Get-Date -Format HH:mm) $N : $line"
  if (($h -join ' ') -match "END $N" -and -not (Test-Path "$L\$N.txt")) {
    & $G compute ssh $V --zone us-central1-b --tunnel-through-iap --command "bash ~/bme/show.sh $N" 2>$null | Out-File -Encoding utf8 "$L\$N.txt"
    "$N PULLED to $L\$N.txt" }
}
