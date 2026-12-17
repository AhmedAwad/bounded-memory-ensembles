# Grid watcher (laptop, scheduled every 15 min). Per VM: runs vm_state.sh (stall guard: stops runs of ours with no progress for 30 min,
# logs STALL), pulls every ENDed stage once (sha-checked, unpacked), and when the VM is IDLE and every stage is pulled, stops the VM
# (user-approved 2026-12-13: switch a machine off when it finishes). Log: checks\vm\grid_watch.log
$G = "C:\Users\Ahmed Awad\gcloud\google-cloud-sdk\bin\gcloud.cmd"; $L = "C:\Work\BUiD\bounded-memory-ensembles\checks\vm"; $Log = "$L\grid_watch.log"
function Write-Log($m) { "$(Get-Date -Format 'yyyy-MM-dd HH:mm') $m" | Add-Content $Log }
New-Item -ItemType Directory -Force $L | Out-Null
# 2026-12-17: VM2 REMOVED. Its work for this study is done, and its idle check (no chain of ours, no java) cannot see other projects:
# at 09:49 it stopped VM2 while another project was running there. Never add a VM here that other projects use.
foreach ($V in @('instance-20261124-045102')) {
  $st = (& $G compute instances describe $V --zone us-central1-b --format='value(status)' 2>$null)
  if ($st -ne 'RUNNING') { Write-Log "$V $st"; continue }
  $h = & $G compute ssh $V --zone us-central1-b --tunnel-through-iap --command 'bash ~/bme/wstate.sh' 2>$null
  if (-not $h) { Write-Log "$V no answer"; continue }
  Write-Log "$V | $(($h | Where-Object { $_ -match 'status done|java=|IDLE' }) -join ' | ')"
  foreach ($x in ($h | Where-Object { $_ -match 'STALL' })) { Write-Log "STALL $V $x" }
  $ended = @($h | Where-Object { $_ -match '^ENDED (\S+)' } | ForEach-Object { ($_ -split ' ')[1] }); $allPulled = $true
  foreach ($N in $ended) {
    # local folder per stage; the same stage name on the other VM goes to <stage>_vmN (marker holds the VM name)
    $D = $N; if (Test-Path "$L\$N\PULLED") { if ((Get-Content "$L\$N\PULLED" -Raw) -eq $V) { continue }; $D = "${N}_" + $(if ($V -eq 'instance-revision-real2') {'vm2'} else {'vm1'}); if (Test-Path "$L\$D\PULLED") { continue } }
    $sha = (& $G compute ssh $V --zone us-central1-b --tunnel-through-iap --command "bash ~/bme/pack.sh $N" 2>$null | Select-Object -Last 1)
    if ($sha) { $sha = $sha.Trim() }
    & $G compute scp "${V}:/home/ahmed_hany_awad_79/bme/dl/$N.tgz" "$L\$D.tgz" --zone us-central1-b --tunnel-through-iap 2>$null | Out-Null
    $loc = if (Test-Path "$L\$D.tgz") { (Get-FileHash "$L\$D.tgz" -Algorithm SHA256).Hash.ToLower() } else { 'none' }
    if ($sha -and $loc -eq $sha) { New-Item -ItemType Directory -Force "$L\$D" | Out-Null; tar -xzf "$L\$D.tgz" -C "$L\$D"; Set-Content "$L\$D\PULLED" $V -NoNewline; Write-Log "PULLED $N from $V into $D sha ok" }
    else { $allPulled = $false; Write-Log "PULL FAILED $N sha vm=$sha local=$loc" } }
  if ($h -contains 'IDLE' -and $allPulled) {
    & $G compute ssh $V --zone us-central1-b --tunnel-through-iap --command 'cp ~/bme/stalls.log ~/bme/dl/ 2>/dev/null; true' 2>$null | Out-Null
    & $G compute instances stop $V --zone us-central1-b 2>$null | Out-Null
    Write-Log "STOPPED $V (idle, all stages pulled): $((& $G compute instances describe $V --zone us-central1-b --format='value(status)' 2>$null))" }
}
