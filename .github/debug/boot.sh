#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later

# Boots the root in $D on this arm64 Linux machine, on the processor (no GPU host), twice:
# the second boot on the Data volume the first one left, as a phone's later boots are. Each
# runs for at most BOOT_SECONDS, watching for the Home Screen (idroid-installd's home-ready),
# then logs where the threads of the processes a boot waits on stand (kDumpSignal), and ends
# the system. The first boot's log is boot1.log, the second's boot.log, all in $OUT.
set -u
D=$1
OUT=$2
BOOT_SECONDS=${BOOT_SECONDS:-600}
mkdir -p "$OUT"
ARGS=$(grep -v '^#' .github/debug/ikernel.args 2>/dev/null | tr '\n' ' ')
IK=$PWD/build/android/ikernel

guests() {
  for p in /proc/[0-9]*; do
    case "$(readlink "$p/exe" 2>/dev/null)" in
      "$IK"*) echo "${p#/proc/}" ;;
    esac
  done
}
table() {
  for p in $(guests); do
    s=$(cat /proc/$p/stat 2>/dev/null) || continue
    rest=${s##*) }
    set -- $rest
    printf '%7s %s cpu %6s thr %3s %s\n' "$p" "$1" "$(( ${12} + ${13} ))" "${18}" "$(cat /proc/$p/comm 2>/dev/null)"
  done | sort -k4 -n -r
}

# The host's view of the terminal's processes (sleep, the shells, login, ptytest) while
# ptytest runs: group, session, terminal and its foreground group, state, and the host signal
# masks, a line where one changed.
sampler() {
  while :; do
    for p in $(guests); do
      c=$(cat /proc/$p/comm 2>/dev/null) || continue
      case "$c" in sleep|zsh|sh|dash|bash|login|ptytest) ;; *) continue ;; esac
      s=$(cat /proc/$p/stat 2>/dev/null) || continue
      rest=${s##*) }
      # shellcheck disable=SC2086
      set -- $rest
      [ "$5" = 0 ] && continue  # no terminal
      m=$(grep -E '^(SigPnd|ShdPnd|SigBlk|SigIgn|SigCgt)' /proc/$p/status 2>/dev/null | awk '{printf "%s%s ", $1, $2}')
      line="$p $c st $1 ppid $2 pgrp $3 sid $4 tty $5 tpgid $6 $m"
      [ "$(cat "$OUT/.s$p" 2>/dev/null)" = "$line" ] && continue
      echo "$line" > "$OUT/.s$p"
      echo "$(date +%s) $line" >> "$OUT/sig.txt"
    done
    sleep 0.5
  done
}

# boot LOG PS HOME: one boot, its log in $OUT/LOG, the process table in $OUT/PS, the second
# it saw the Home Screen in $OUT/HOME.
boot() {
  log=$OUT/$1
  rm -f "$D/root/private/var/idroid/home-ready"
  echo "ikernel $ARGS"
  # shellcheck disable=SC2086
  "$IK" --root "$D/root" --panel-port 27042 --guest-env CA_DISABLE_ASYNCHRONOUS=1 $ARGS /sbin/launchd \
    > "$log" 2>&1 < /dev/null &
  start=$(date +%s)
  sampler &
  sampler_pid=$!
  home=
  n=0
  while :; do
    sleep 5
    now=$(( $(date +%s) - start ))
    if [ -z "$home" ] && [ -e "$D/root/private/var/idroid/home-ready" ]; then
      home=$now
      echo "the Home Screen is up at $now s"
      echo "$now" > "$OUT/$3"
      if [ -n "${GAI:-}" ]; then
        # getaddrinfo in a program of its own beside the booted system (its own arena), through
        # the booted system's mDNSResponder socket.
        sleep 20
        # shellcheck disable=SC2086
        timeout 90 "$IK" --root "$D/root" --scratch "$OUT/scratch" --panel-port 0 /gai $GAI > "$OUT/gai.txt" 2>&1 || true
        grep -a 'gai:' "$OUT/gai.txt" || tail -5 "$OUT/gai.txt"
      fi
    fi
    # The screen: the lock screen, then swiped up, 40 s after the Home Screen; again later.
    if [ -n "$home" ] && [ -z "${shot1:-}" ] && [ $((now - home)) -ge 40 ]; then
      shot1=1
      timeout 120 python3 tools/panel.py wake shot "$OUT/lock.png" \
        swipe 0.5 0.995 0.5 0.4 0.25 shot "$OUT/home.png" \
        swipe 0.5 0.999 0.5 0.3 0.8 shot "$OUT/home2.png" \
        tap 0.5 0.5 shot "$OUT/home3.png" \
        key power sleep 2 wake sleep 1 swipe 0.5 0.45 0.5 0.45 1.6 sleep 3 shot "$OUT/edit.png" \
        tap 0.84 0.905 sleep 4 shot "$OUT/gallery.png" \
        swipe 0.5 0.7 0.5 0.35 0.4 sleep 2 shot "$OUT/gallery2.png" || true
    fi
    if [ -n "$home" ] && [ -z "${shot2:-}" ] && [ $((now - home)) -ge 200 ]; then
      shot2=1
      timeout 90 python3 tools/panel.py shot "$OUT/later.png" || true
    fi
    n=$((n + 1))
    if [ $((n % 12)) = 0 ]; then
      { echo "== $now s"; table; } >> "$OUT/$2"
      echo "$now s: $(guests | wc -l) processes, log $(wc -c < "$log") bytes"
    fi
    [ -n "$home" ] && [ $((now - home)) -ge "${KEEP_SECONDS:-30}" ] && break
    [ "$now" -ge "$BOOT_SECONDS" ] && break
  done
  kill "$sampler_pid" 2>/dev/null
  { echo "== end, $(( $(date +%s) - start )) s"; table; } >> "$OUT/$2"
  [ -n "$home" ] || echo "no Home Screen in $BOOT_SECONDS s"

  # Where the threads of every process stand, one process at a time (kDumpSignal sends it on
  # to each thread 20 ms apart).
  echo "=== thread dumps" >> "$log"
  for p in $(guests); do
    c=$(cat /proc/$p/comm 2>/dev/null) || continue
    t=$(ls /proc/$p/task 2>/dev/null | wc -l)
    echo "=== $c ($p)" >> "$log"
    kill -PWR "$p" 2>/dev/null
    sleep "$(awk -v t="$t" 'BEGIN { printf "%.2f", 0.4 + t * 0.03 }')"
  done
  sleep 2
  for p in $(guests); do kill -9 "$p" 2>/dev/null; done
  sleep 3
  grep -c . "$log"
}

if [ "${ONE_BOOT:-}" ]; then
  boot boot.log ps.txt home-ready
  exit 0
fi
echo "== first boot"
boot boot1.log ps1.txt home-ready1
# As the app before each boot.
build/host/fwprep job -root "$D/root"
build/host/fwprep data -root "$D/root" -ikernel "$IK"
echo "== second boot"
boot boot.log ps.txt home-ready
