#!/usr/bin/env bash
# Generates app/src/main/res/raw/alarm_fallback.ogg, the tone an alarm falls back to when no other sound can be read.
# It is synthesised here, so it is the project's own and under its licence.
#
#   scripts/make-alarm-tone.sh
#
# A 1.2 s loop: three short two-note beeps (880 Hz with its octave), then a rest. Each beep ramps in and out over 5 ms
# so it does not click, and the loop ends in silence so it repeats seamlessly. Opus in Ogg, which Android plays.
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"
out=app/src/main/res/raw/alarm_fallback.ogg

# p is the time within one 0.2 s beep slot; a beep sounds for the first 0.12 s of the first three slots.
p='mod(t,0.2)'
envelope="lt($p,0.12)*lt(t,0.6)*min(1,min($p/0.005,(0.12-$p)/0.005))"
tone='(0.6*sin(2*PI*880*t)+0.3*sin(2*PI*1760*t))'

ffmpeg -hide_banner -loglevel error -y \
  -f lavfi -i "aevalsrc=exprs='${tone}*${envelope}':sample_rate=48000:duration=1.2" \
  -ac 1 -c:a libopus -b:a 48k -map_metadata -1 -fflags +bitexact -flags:a +bitexact \
  "$out"

echo "wrote $out"
