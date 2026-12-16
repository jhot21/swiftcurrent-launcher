# Swiftcurrent

A minimal, list-based Android home screen. Your favorites, the next thing on your
calendar, and nothing else; everything beyond that is a swipe away.

## Install

Prebuilt APKs are attached to [Releases](../../releases); there is no store listing.
Or build it from source (see [Build](#build)), then install the APK and pick
Swiftcurrent under **Settings → Apps → Default apps → Home app**. Being the
default home app is what lets Android show the launcher its app shortcuts.

Requires Android 14 (API 34) or newer.

## Getting started

The home screen holds a clock, the date, the next thing on your calendar, and a
short list of favorites — nothing you did not put there.

- **Swipe up** to search apps, app shortcuts and contacts.
- **Swipe up from the right edge** to open the A–Z app list, then slide along the
  letters to jump to one. The star at the top of the strip goes to favorites and
  the ring at the bottom opens Settings.
- **Swipe right on an item** for its pop-up: an app's own shortcuts, a folder's
  contents, or the actions you can take on it.
- **Long-press an item** to rename it, pick its shortcuts, add it to favorites or
  hide it.
- **Swipe down** to open the notification shade.
- **Double-tap the alphabet** to lock the screen. That needs the accessibility
  service, which Android may hide behind "allow restricted settings" in App info
  for anything installed outside a store.

Favorites can be apps, app shortcuts or folders, and the list has its own editor
for order and contents. Settings covers Home spacing, hidden apps, pop-up
folders, which shortcuts search shows, gesture and haptic options, and backup and
restore of your setup.

## Context favorites

A favorite can be shown only in some situations. Open its edit sheet (long-press
it on Home, or the pencil in the favorites editor) and add conditions under
**Show when…**:

- **Bluetooth**: a particular paired device, or any device, is connected or not
  connected (for example, show a podcast app while `My Earbuds` is connected).
- **Meld mode**: a [Meld](https://github.com/jhot21/meld) mode, such as `Work`,
  is active or inactive. Needs Meld 1.3.0 or newer.

All of a favorite's conditions must hold for it to appear. The rows below it move
up while it is hidden; Home never scrolls, so when everything does not fit, the
bottom gap shrinks first and then rows drop off the bottom.

Swiftcurrent asks for `BLUETOOTH_CONNECT` the first time you add a Bluetooth
condition, and for Meld's `me.jhot.meld.permission.READ_MODES` the first time you
add a Meld condition; nothing is requested before that. When the state cannot be
read (permission denied, Meld not installed or not responding), the last known
state is kept, and if there is none yet the favorite stays hidden.

Install Meld before Swiftcurrent asks for `READ_MODES`: Android only grants a
permission an installed app defines. If Swiftcurrent was installed first, relaunch
or reinstall it after installing Meld.

A condition on a device that is no longer paired, or on a Meld mode that no
longer exists, never matches; the editor outlines it in red.

## Alarms

Swiftcurrent has its own alarm clock. Tap the time on Home to open the list. An
alarm can ring once, on a date, on chosen weekdays, or a set time before a
calendar event (from the agenda sheet, hold an event and choose Create alarm; it
follows the event if it moves and goes away if it is deleted). The list, editor
and ring screen follow Google Clock's layout, with Snooze and Stop. Long-press the
time to open Google Clock instead. Silence-after, snooze length, volume, gradual
volume and the first day of the week are under the list's menu, Settings.

Other apps can use it too. Tasker and similar apps can send `SET_ALARM`,
`DISMISS_ALARM` and `SNOOZE_ALARM`, which Android only lets through for apps
holding Clock's `com.android.alarm.permission.SET_ALARM`; `SHOW_ALARMS` opens the
list. If Google Clock is installed, Android shows a chooser for an implicit
`SET_ALARM`; in Tasker use **Send Intent** with package `me.jhot.swiftcurrent` to
skip it.

Permissions, all for alarms:

- `USE_EXACT_ALARM`: ring at the exact minute.
- `USE_FULL_SCREEN_INTENT`: show the ring screen over the lock screen.
- `POST_NOTIFICATIONS`: the ringing, snoozed and missed notices. Swiftcurrent asks
  at runtime, and a banner on the alarm list tells you when alarms are not
  healthy (notifications off, for example). The ring screen still opens without it
  while Swiftcurrent is the home app.
- `FOREGROUND_SERVICE_SYSTEM_EXEMPTED`: keep the ring playing.
- `RECEIVE_BOOT_COMPLETED`: set alarms again after a restart, update or clock change.
- `WAKE_LOCK` and `VIBRATE`: wake the device and vibrate.

Limits: force-stopping the app cancels its alarms until it next starts. Do Not
Disturb on "Total silence" mutes alarms; "Alarms only" does not. Before the first
unlock after a restart an alarm still rings, with the bundled tone, but requests
from other apps are not handled. There is no power-off alarm. There are no
timers, stopwatch, world clock or Bedtime; use Clock for those.

## Privacy

No ads and no tracking. The only things the app itself sends over the network
are web search suggestions and weather, both off until switched on. Web search
suggestions, switched on in Search settings, send what you type after a web bang
to that engine as you type. When switched on, weather sends the phone's coarse
location, rounded to about 1 km, to api.weather.gov (the US National Weather
Service) only when Home is opened and the forecast is missing or older than 30
minutes by default, with no account or device information. A failed request is
not retried for about five minutes and is tried again the next time Home is
opened after that. Contacts, calendar data and other searches are never sent.
Contacts and calendar data are read on the device, only when a permission is
granted. The backup file is the only way your setup leaves the app, and
Android's own backup deliberately skips it. A web search (`!k`, `!ddg`) hands
what you typed to your browser and the engine you chose. You can add engines of
your own, or switch these two off, in Search settings, where each engine can
also be given a browser of its own.

## Build

You need JDK 17 and an Android SDK with platform 37.1.

```sh
./gradlew assembleDebug
```

See [CONTRIBUTING.md](docs/CONTRIBUTING.md) for the full build and contribution
notes and [ARCHITECTURE.md](docs/ARCHITECTURE.md) for how the code fits together.

## Credits

Swiftcurrent started as a fork of
[Victoria Launcher](https://github.com/adelmonte/victoria-launcher) by adelmonte and
has since been rebuilt. Its design owes a lot to
[Niagara Launcher](https://niagaralauncher.app), which set the bar for a list-based
home screen. Parts of search were inspired by
[Sesame Shortcuts](https://play.google.com/store/apps/details?id=ninja.sesame.app.edge). The alarm ring's volume ramp and
call handling are derived in part from [BlackyHawky/Clock](https://github.com/BlackyHawky/Clock) (GPL-3.0) and the Android
Open Source Project's DeskClock it builds on (Apache-2.0); the notice is in `Klaxon.kt`. None of these projects is
affiliated with this one.

## License

GPL-3.0-or-later — see [LICENSE](LICENSE).
