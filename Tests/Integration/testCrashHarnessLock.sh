#!/usr/bin/env bash
# Script-level test of runCrashHarness.sh's sclang lock. No real sclang: a fake
# `sclang` first in PATH logs when it runs, prints the harness's "@@ DONE" marker
# and writes a one-case TSV. It uses a private lock file, never the shared one.
#
# usage: Tests/Integration/testCrashHarnessLock.sh [path/to/runCrashHarness.sh]
# Exits 0 when every check passes, 1 otherwise.
set -u
here=$(cd "$(dirname "$0")" && pwd)
harness=${1:-$here/runCrashHarness.sh}
tmp=$(mktemp -d "${TMPDIR:-/tmp}/i8t-locktest.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
lock=$tmp/sclang.lock
events=$tmp/events
fails=0; passes=0
ok() { passes=$((passes + 1)); echo "PASS $1"; }
bad() { fails=$((fails + 1)); echo "FAIL $1"; }

mkdir "$tmp/bin"
cat > "$tmp/bin/sclang" <<'EOF'
#!/usr/bin/env bash
echo "start $(date +%s.%N)" >> "$I8T_TEST_EVENTS"
echo "@@ 1 1 fake case"
sleep "${I8T_TEST_RUN:-2}"
printf 'id\tlk\tresult\tarea\tdesc\tflags\tcall_error\tcall_backtrace\tplay_errors\tnotes\n1\t5\tPASS\tfake\tfake case\t\t\t\t\t\n' > "$I8T_CRASH_OUT"
echo "end $(date +%s.%N)" >> "$I8T_TEST_EVENTS"
echo "@@ DONE"
EOF
chmod +x "$tmp/bin/sclang"
export PATH="$tmp/bin:$PATH" I8T_TEST_EVENTS=$events I8T_SCLANG_LOCK=$lock
# never fall through to a real, unlocked sclang
[ "$(command -v sclang)" = "$tmp/bin/sclang" ] || { echo "FAIL fake sclang not first in PATH"; exit 1; }
: > "$tmp/conf.yaml"

# the [start, end] runs in $events overlap?
overlap() {
  awk '$1 == "start" { s[++n] = $2 } $1 == "end" { e[++m] = $2 }
    END { for (i = 1; i <= n; i++) for (j = i + 1; j <= n; j++)
      if (s[j] < e[i] && s[i] < e[j]) { print "overlap"; exit } }' "$events"
}

# 1. two concurrent harness starts serialize (one sclang at a time)
: > "$events"
"$harness" "$tmp/conf.yaml" "$tmp/a.tsv" > "$tmp/a.out" 2>&1 &
p1=$!
"$harness" "$tmp/conf.yaml" "$tmp/b.tsv" > "$tmp/b.out" 2>&1 &
p2=$!
wait $p1; wait $p2
if [ "$(grep -c start "$events")" = 2 ] && [ -z "$(overlap)" ]; then ok "two concurrent starts serialize"
else bad "two concurrent starts overlap: $(tr '\n' ' ' < "$events")"; fi

# 2. a start wrapped in flock on the same lock (as the lanes run it) does not deadlock,
#    and reports as main does (untouched pin: same summary, same TSV)
: > "$events"
if timeout 30 flock "$lock" "$harness" "$tmp/conf.yaml" "$tmp/w.tsv" > "$tmp/w.out" 2>&1; then
  ok "a flock-wrapped start finishes (no deadlock)"
else bad "a flock-wrapped start did not finish in 30 s (exit $?)"; fi
if grep -q '^PASS 1 *$' "$tmp/w.out" && [ "$(sed -n 2p "$tmp/w.tsv" | cut -f3)" = PASS ]; then
  ok "wrapped: summary and TSV as main"
else bad "wrapped: summary/TSV differ: $(tr '\n' '|' < "$tmp/w.out")"; fi

# 3. a start while another process holds the lock waits for it
: > "$events"
flock "$lock" sh -c "sleep 3; echo \"held \$(date +%s.%N)\" >> '$events'" &
holder=$!
sleep 0.5
"$harness" "$tmp/conf.yaml" "$tmp/h.tsv" > "$tmp/h.out" 2>&1
wait $holder
if awk '$1 == "held" { h = $2 } $1 == "start" { s = $2 } END { exit !(h != "" && s >= h) }' "$events"; then
  ok "a start waits for the lock holder"
else bad "a start ran while the lock was held: $(tr '\n' ' ' < "$events")"; fi

# 4. I8T_SCLANG_LOCK=none runs without the lock (does not wait for a holder)
: > "$events"
flock "$lock" sleep 6 &
holder=$!
sleep 0.5
t0=$(date +%s)
(cd "$tmp" && I8T_SCLANG_LOCK=none timeout 30 "$harness" "$tmp/conf.yaml" "$tmp/n.tsv" > "$tmp/n.out" 2>&1)
t1=$(date +%s)
kill $holder 2> /dev/null; wait $holder 2> /dev/null
if [ $((t1 - t0)) -lt 5 ] && grep -q '^PASS 1 *$' "$tmp/n.out" && [ ! -e "$tmp/none" ]; then ok "I8T_SCLANG_LOCK=none does not wait or lock"
else bad "I8T_SCLANG_LOCK=none took $((t1 - t0)) s or locked a file named none"; fi

echo "testCrashHarnessLock: passes $passes  failures $fails"
[ "$fails" = 0 ]
