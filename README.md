# Swiftcurrent

A minimal Android launcher built around efficiency and quick access to the things you need.

## Features

- **Favorites list**

  Add apps, shortcuts and folders to the home screen for quick access.

- **Conditional favorites**

  Show favorites based upon connection to specific Bluetooth devices or the status of
  [Meld](https://github.com/jhot21/meld) modes.

- **App list with quick and intuitive alphabetic scroll**

  Quickly jump to the letter of the app you're looking for. Hide apps you don't care about.

- **Agenda widget**

  See your next event at a glance and tap to open a sheet with all your upcoming events. Tap an event
  to see its details and alarms, open it in your calendar, create a Tasks.org task or a memo, open its
  link or location, share it or hide it.

- **Alarms**

  Tap the clock to jump to alarms managed by Swiftcurrent. Set them relative to a calendar event (from
  the agenda sheet), and they update if the event changes; schedule them for a date; or create recurring
  alarms like you're used to.

- **Weather widget** (US only)

  See the current conditions on the home screen and tap for day and night forecasts that expand to show
  informative graphs.

- **Powerful search**

  Search your apps, contacts, calendar and even the web. App shortcuts are indexed so you can discover
  them and search them quickly. All of a contact's contact methods are gathered together, so you can get
  in touch way faster than tapping through various messaging and calling apps. Results are ranked by how
  often you use them.

- **Your own look**

  The default is light text on black. Change it to another color theme (including colors taken from your
  wallpaper) or dot color, show your wallpaper behind the launcher with adjustable dimming, switch to dark
  text for pale backgrounds, hide the status bar, or lead each row with a dot, nothing, the app's icon,
  its themed icon or an icon from an icon pack. Any app, shortcut or folder can have an icon you picked.

## Screenshots

<p>
  <img src="docs/images/home.png" width="240" alt="Home: clock, weather, the next event and seven favorites">
  <img src="docs/images/folder.png" width="240" alt="A Media folder opened from Home">
  <img src="docs/images/app-list.png" width="240" alt="The app list with the alphabet along the right edge">
</p>
<p>
  <img src="docs/images/search.png" width="240" alt="Search showing a contact with calling and messaging methods">
  <img src="docs/images/agenda.png" width="240" alt="The agenda sheet with several calendars, locations and an alarm">
</p>
<p>
  <img src="docs/images/weather.png" width="240" alt="The weather sheet's day and night forecasts">
  <img src="docs/images/weather-day.png" width="240" alt="A day expanded into temperature, wind, precipitation and sky graphs">
</p>

The people, events and addresses shown are made up.

## Install

Swiftcurrent needs Android 14 or newer. There is no store listing.

**From GitHub:** download `swiftcurrent-<version>.apk` from the
[latest release](https://github.com/jhot21/swiftcurrent-launcher/releases/latest) and install it. Skip the
`-debug.apk`, which is for development: the two are signed with different keys, so switching between them
means uninstalling first, which erases your setup.

**With [Obtainium](https://github.com/ImranR98/Obtainium)**, to get updates automatically:

1. Add an app with the URL `https://github.com/jhot21/swiftcurrent-launcher`.
2. Set **Filter APKs by regular expression** to
   `^swiftcurrent-[0-9.]+(-(beta|rc)\.[0-9]+)?\.apk$` so that it picks the right file.
3. Turn on **Include prereleases** only if you want betas.

Then pick Swiftcurrent under **Settings → Apps → Default apps → Home app**. Being the default home app is
also what lets Android show the launcher its app shortcuts.

## Getting started

The home screen holds a clock, the date, the next thing on your calendar and a short list of favorites:
nothing you did not put there.

- **Swipe up** to search apps, app shortcuts and contacts.
- **Swipe up from the right edge** to open the A–Z app list, then slide along the letters to jump to one.
  The star at the top of the strip goes to favorites and the ring at the bottom opens Settings.
- **Swipe right on an item** for its pop-up: an app's own shortcuts, a folder's contents, or the actions
  you can take on it.
- **Long-press an item** to rename it, change its icon, pick its shortcuts, add it to favorites or hide it.
  Long-pressing a line in a pop-up goes straight to its icon.
- **Swipe down** to open the notification shade.
- **Double-tap the alphabet** to lock the screen. That needs the accessibility service, which Android may
  hide behind "allow restricted settings" in App info for anything installed outside a store.

Favorites can be apps, app shortcuts or folders, and the list has its own editor for order and contents.
Settings covers appearance, home spacing, hidden apps, pop-up folders, which shortcuts search shows,
gesture and haptic options, and backup and restore of your setup.

## Context favorites

A favorite can be shown only in some situations. Open its edit sheet (long-press it on Home, or tap the
pencil in the favorites editor) and add conditions under **Show when…**:

- **Bluetooth:** a particular paired device, or any device, is connected or not connected (for example,
  show a podcast app while your earbuds are connected).
- **Wi-Fi:** the phone is, or is not, on a network with a particular name. On the card you can pin it to
  particular access points (handy when the name is a common one); a router usually has a different one for
  each band. Android ties reading a network's name to **precise location**, so it needs that permission and
  location switched on. Apps cannot list your saved networks, so the picker offers the one you are on, ones
  Swiftcurrent has seen since you granted the permission, and a box to type a name.
- **Meld mode:** a [Meld](https://github.com/jhot21/meld) mode, such as `Work`, is active or inactive.
  Needs Meld 1.3.0 or newer.

All of a favorite's conditions must hold for it to appear. The rows below it move up while it is hidden.
Home never scrolls, so when everything does not fit, the bottom gap shrinks first and then rows drop off
the bottom.

Swiftcurrent asks for Bluetooth, location or Meld access only when you first add a condition that needs it. When the
state cannot be read, the last known state is kept, and if there is none the favorite stays hidden. A
condition on a device or mode that no longer exists never matches, and the editor outlines it in red.

Wi-Fi differs in one case: once you are on another connection whose name cannot be read (location off, say),
the old name is not kept and the favorite hides. Its card says what is in the way.

Install Meld before Swiftcurrent asks for access to it: Android only grants a permission that an installed
app defines. If Swiftcurrent was installed first, relaunch or reinstall it after installing Meld.

## Alarms

Swiftcurrent has its own alarm clock. Tap the time on Home to open the list; long-press it to open Google
Clock instead. An alarm can ring once, on a date, on chosen weekdays, or a set time before a calendar event
(hold the event in the agenda sheet and choose **Create alarm**; the alarm follows the event if it moves and
goes away if it is deleted). Silence-after, snooze length, volume, gradual volume and the first day of the
week are under the list's menu, **Settings**.

Tasker and similar apps can use it too, with `SET_ALARM`, `DISMISS_ALARM` and `SNOOZE_ALARM`, and
`SHOW_ALARMS` opens the list. Android only lets the first three through for apps that hold Clock's
`com.android.alarm.permission.SET_ALARM` permission. If Google Clock is installed, Android shows a chooser for `SET_ALARM`; in
Tasker use **Send Intent** with package `me.jhot.swiftcurrent` to skip it.

Allow notifications so that ringing, snoozed and missed alarms can tell you about themselves. A banner on
the alarm list says when something would stop alarms working.

Limits:

- Force-stopping the app cancels its alarms until it next starts.
- Do Not Disturb on "Total silence" mutes alarms; "Alarms only" does not.
- Before the first unlock after a restart an alarm still rings, with the bundled tone, but requests from
  other apps are not handled.
- There is no power-off alarm, and no timers, stopwatch, world clock or Bedtime. Use Clock for those.

## Privacy

No ads and no tracking. The only things the app itself sends over the network are web search suggestions
and weather, and both are off until you switch them on.

- **Weather** sends the phone's coarse location, rounded to about 1 km, to api.weather.gov (the US National
  Weather Service), with no account or device information. It only does so when Home is opened and the
  forecast is missing or older than 30 minutes by default. A failed request is not retried for about five
  minutes.
- **Web search suggestions**, switched on in Search settings, send what you type after a web bang (such as
  `!k` for Kagi or `!ddg` for DuckDuckGo) to that engine as you type.

Precise location, asked for only by Wi-Fi conditions, is used only to read the network's name. The names
it has seen stay on the phone and are left out of backups; weather still gets only coarse positions.

Contacts and calendar data are read on the device, only when you grant the permission, and are never sent.
Neither are your other searches. A web search hands what you typed to your browser and the engine you
chose; you can add your own engines, switch the built-in ones off, and give each its own browser.

The backup file is the only way your setup leaves the app, and Android's own backup deliberately skips it.

## Contributing

See [CONTRIBUTING.md](docs/CONTRIBUTING.md) to build and contribute, and
[ARCHITECTURE.md](docs/ARCHITECTURE.md) for how the code fits together.

## Credits

Swiftcurrent started as a fork of [Victoria Launcher](https://github.com/adelmonte/victoria-launcher) by
adelmonte and has since been rebuilt. Its design owes a lot to
[Niagara Launcher](https://niagaralauncher.app), which set the bar for a list-based home screen. Parts of
search were inspired by
[Sesame Shortcuts](https://play.google.com/store/apps/details?id=ninja.sesame.app.edge). The alarm ring's
volume ramp and call handling are derived in part from
[BlackyHawky/Clock](https://github.com/BlackyHawky/Clock) (GPL-3.0) and the Android Open Source Project's
DeskClock it builds on (Apache-2.0); the notice is in `Klaxon.kt`. None of these projects is affiliated
with this one.

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).
