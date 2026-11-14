#!/usr/bin/env bash
# Runs crashHarness.scd to the end even when a case hangs the interpreter:
# if no new case starts for $STALL seconds, the case is recorded as HANG,
# sclang is killed and the harness resumes at the next case.
# No server is booted (see Tests/Utilities/I8THeadless.sc).
#
# usage: Tests/Integration/runCrashHarness.sh <sclang-conf.yaml> [out.tsv]
#   conf.yaml: includePaths: [<repo>/Classes, <repo>/Extensions, <repo>/Tests]
# Prints the non-PASS cases ranked by likelihood (lk) at the end.
set -u
here=$(cd "$(dirname "$0")" && pwd)
conf=${1:?usage: $0 <sclang-conf.yaml> [out.tsv]}
out=${2:-${TMPDIR:-/tmp}/i8t-crash.tsv}
log=${out%.tsv}.log
STALL=${STALL:-20}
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
