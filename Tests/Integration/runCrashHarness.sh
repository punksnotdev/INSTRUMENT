#!/usr/bin/env bash
# Runs crashHarness.scd to the end even when a case hangs the interpreter:
# if no new case starts for $STALL seconds, the case is recorded as HANG,
# sclang is killed and the harness resumes at the next case.
# No server is booted (see Tests/Utilities/I8THeadless.sc).
#
# usage: Tests/Integration/runCrashHarness.sh <sclang-conf.yaml> [out.tsv]
#   conf.yaml: includePaths: [<repo>/Classes, <repo>/Extensions, <repo>/Tests]
# Prints the non-PASS cases ranked by likelihood (lk) at the end.
#
# One headless sclang at a time on this host: the harness takes the shared sclang
# lock itself (I8T_SCLANG_LOCK, default below; =none runs unlocked) and holds it
# for the whole run. Wrapping it in `flock <lock> runCrashHarness.sh ...` (as the
# lanes did before) still works: flock passes its locked fd down, the harness finds
# it and locks that same fd (instant) instead of opening the lock again, which
# would wait on its own parent forever. Do not wrap it with `flock -o` (that
# closes the fd): it would deadlock.
# The default lock path is the lanes' host's. On another machine set
# I8T_SCLANG_LOCK=<your lock file> (or none); a lock file that cannot be opened
# (missing folder) gets a warning and an unlocked run.
set -u
here=$(cd "$(dirname "$0")" && pwd)
conf=${1:?usage: $0 <sclang-conf.yaml> [out.tsv]}
out=${2:-${TMPDIR:-/tmp}/i8t-crash.tsv}
log=${out%.tsv}.log
STALL=${STALL:-20}

lock=${I8T_SCLANG_LOCK:-/home/furenku/orca/workspaces/INSTRUMENT/.sclang.lock}
if [ "$lock" != none ]; then
  if ! command -v flock > /dev/null || ! : >> "$lock" 2> /dev/null; then
    echo "runCrashHarness: no flock(1) or cannot open $lock: running without the sclang lock" >&2
  else
    lockfd=""
    for f in /proc/$$/fd/*; do
      if [ "$f" -ef "$lock" ]; then lockfd=${f##*/}; break; fi
    done
    [ -n "$lockfd" ] || exec {lockfd}>> "$lock"
    if ! flock -n "$lockfd"; then
      echo "runCrashHarness: waiting for the sclang lock $lock" >&2
      flock "$lockfd"
    fi
  fi
fi
rm -f "$out"; : > "$log"
from=1; skip=""

while :; do
  QT_QPA_PLATFORM=offscreen I8T_CRASH_FROM=$from I8T_CRASH_SKIP=$skip I8T_CRASH_OUT=$out \
    timeout 900 sclang -l "$conf" "$here/crashHarness.scd" >> "$log" 2>&1 &
  pid=$!
  last=""; still=0; hung=""
  while kill -0 "$pid" 2>/dev/null; do
    sleep 1
    cur=$(grep -a '^@@ ' "$log" | tail -1)
    if [ "$cur" = "$last" ]; then still=$((still + 1)); else still=0; last=$cur; fi
    case "$cur" in "@@ DONE"*) continue ;; esac
    if [ "$still" -ge "$STALL" ]; then
      hung=$(echo "$cur" | awk '{print $3}')
      kill "$pid"; wait "$pid" 2>/dev/null
      break
    fi
  done
  wait "$pid" 2>/dev/null
  if [ -n "$hung" ]; then
    desc=$(echo "$last" | cut -d' ' -f4-)
    printf '%s\t?\tHANG\t?\t%s\t\tinterpreter stuck > %ss (killed)\t\t\t\n' "$hung" "$desc" "$STALL" >> "$out"
    echo "runCrashHarness: case $hung hung, resuming at $((hung + 1))" | tee -a "$log"
    from=$((hung + 1))
    continue
  fi
  break
done

echo
echo "==== runCrashHarness: all cases (TSV: $out, log: $log) ===="
awk -F'\t' 'NR > 1 { n[$3]++ } END { for (k in n) printf "%s %d  ", k, n[k]; print "" }' "$out"
echo
echo "==== not PASS / flagged, most likely first ===="
awk -F'\t' 'NR > 1 && ($3 != "PASS" || $6 != "" || $10 ~ /SILENT/) {
    why = ($7 != "") ? $7 : (($9 != "") ? $9 : $10)
    if (length(why) > 120) why = substr(why, 1, 120) "..."
    printf "%s\t%3s lk%s %-6s %s%s  ->  %s\n", $2, $1, $2, $3, $5, ($6 != "" ? "  {" $6 "}" : ""), why
  }' "$out" | sort -t$'\t' -k1,1r -s | cut -f2-
