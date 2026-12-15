#!/usr/bin/env bash
# Inserts synthetic contacts, a name and one phone number each, for the search benchmark.
# Emulator only: it refuses any other serial. Safe to rerun; it does nothing once they are there.
# If a run is interrupted, delete the account's contacts before rerunning: the resume point is the
# row count, so a gap left by one interrupted worker would be filled twice.
set -euo pipefail

serial="${1:-emulator-5554}"
count="${2:-1500}"
workers="${3:-4}"
case "$serial" in
  emulator-*) ;;
  *) echo "refusing to seed $serial: emulator only" >&2; exit 1 ;;
esac

account_type="swiftcurrent.seed"
existing="$(adb -s "$serial" shell "content query --uri content://com.android.contacts/raw_contacts --projection _id --where \"account_type='$account_type' AND deleted=0\"" | grep -c '^Row:' || true)"
if [ "$existing" -ge "$count" ]; then
  echo "$existing seeded contacts already present"
  exit 0
fi

# Every insert starts a process on the device, so one worker needs hours for 1500 contacts. The
# workers take disjoint ranges of the numbering, which the provider handles fine; the speed-up is
# close to linear up to the emulator's core count.
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# device_script <first> <last> <file>
device_script() {
  cat > "$3" <<DEVICE
i=$1
while [ \$i -le $2 ]; do
  n=\$(printf '%04d' \$i)
  # Every 50th name contains "matt", the benchmark's query.
  if [ \$((i % 50)) -eq 0 ]; then name="Matt Person \$n"; else name="Test Person \$n"; fi
  content insert --uri content://com.android.contacts/raw_contacts --bind account_type:s:$account_type --bind account_name:s:seed --bind sourceid:s:\$n
  id=\$(content query --uri content://com.android.contacts/raw_contacts --projection _id --where "account_type='$account_type' AND sourceid='\$n' AND deleted=0" | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -n 1)
  content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:\$id --bind mimetype:s:vnd.android.cursor.item/name --bind "data1:s:\$name"
  content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:\$id --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:+1555010\$n --bind data2:i:2
  i=\$((i + 1))
done
DEVICE
}

todo=$((count - existing))
per=$(((todo + workers - 1) / workers))
echo "inserting $todo contacts with $workers workers"
pids=()
for ((w = 0; w < workers; w++)); do
  first=$((existing + w * per + 1))
  last=$((existing + (w + 1) * per))
  [ "$last" -gt "$count" ] && last="$count"
  [ "$first" -gt "$last" ] && continue
  device_script "$first" "$last" "$tmp/worker$w.sh"
  adb -s "$serial" push "$tmp/worker$w.sh" "/data/local/tmp/seed-contacts-$w.sh" >/dev/null
  adb -s "$serial" shell sh "/data/local/tmp/seed-contacts-$w.sh" &
  pids+=($!)
done
status=0
for pid in "${pids[@]}"; do wait "$pid" || status=1; done
for ((w = 0; w < workers; w++)); do adb -s "$serial" shell rm -f "/data/local/tmp/seed-contacts-$w.sh"; done
[ "$status" -eq 0 ] || { echo "a worker failed; delete the seeded contacts and rerun" >&2; exit 1; }
echo "done"
