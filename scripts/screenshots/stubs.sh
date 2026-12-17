#!/usr/bin/env bash
# Builds and installs empty apps that carry the names shown in the README screenshots, which the emulator
# does not have. Signal and WhatsApp also claim their contact row types, so search offers those methods.
# Emulator only.
set -euo pipefail

serial="${1:-emulator-5554}"
case "$serial" in
  emulator-*) ;;
  *) echo "refusing to install on $serial: emulator only" >&2; exit 1 ;;
esac

sdk="${ANDROID_HOME:?ANDROID_HOME is not set; run through mise}"
tools="$(ls -d "$sdk"/build-tools/* | sort -V | tail -n 1)"
platform="$(ls -d "$sdk"/platforms/android-* | sort -V | tail -n 1)/android.jar"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# build <package suffix> <label> [mimetype...]
build() {
  local name="$1" label="$2"
  shift 2
  local filters="" type
  for type in "$@"; do
    filters+="<intent-filter><action android:name=\"android.intent.action.VIEW\"/><category android:name=\"android.intent.category.DEFAULT\"/><data android:mimeType=\"$type\"/></intent-filter>"
  done
  cat > "$tmp/AndroidManifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="shots.stub.$name">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="35"/>
  <application android:label="$label" android:hasCode="false">
    <activity android:name="android.app.Activity" android:exported="true">
      <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
      $filters
    </activity>
  </application>
</manifest>
XML
  "$tools/aapt2" link -o "$tmp/$name.apk" -I "$platform" --manifest "$tmp/AndroidManifest.xml"
  "$tools/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android "$tmp/$name.apk"
  adb -s "$serial" install -r "$tmp/$name.apk" >/dev/null
}

item=vnd.android.cursor.item
build sonos "Sonos"
build symfonium "Symfonium"
build lissen "Lissen"
build jellyfin "Jellyfin"
build plex "Plex"
build ytmusic "YT Music"
build homeassistant "Home Assistant"
build memos "Memos"
build signal "Signal" "$item/vnd.org.thoughtcrime.securesms.contact" "$item/vnd.org.thoughtcrime.securesms.call" \
  "$item/vnd.org.thoughtcrime.securesms.videocall"
build whatsapp "WhatsApp" "$item/vnd.com.whatsapp.profile" "$item/vnd.com.whatsapp.voip.call" \
  "$item/vnd.com.whatsapp.video.call"
echo "installed the placeholder apps"
