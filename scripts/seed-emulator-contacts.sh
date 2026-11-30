#!/usr/bin/env bash
# Inserts synthetic contacts, a name and one phone number each, for the search benchmark.
# Emulator only: it refuses any other serial. Safe to rerun; it does nothing once they are there.
set -euo pipefail

serial="${1:-emulator-5554}"
count="${2:-1500}"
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

# One script run on the device: a separate adb call per insert would take many minutes.
script="$(mktemp)"
trap 'rm -f "$script"' EXIT
cat > "$script" <<DEVICE
i=$((existing + 1))
while [ \$i -le $count ]; do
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
adb -s "$serial" push "$script" /data/local/tmp/seed-contacts.sh >/dev/null
echo "inserting $((count - existing)) contacts (slow: each insert starts a process, so this took about 2.5 hours)"
adb -s "$serial" shell sh /data/local/tmp/seed-contacts.sh
adb -s "$serial" shell rm /data/local/tmp/seed-contacts.sh
echo "done"
