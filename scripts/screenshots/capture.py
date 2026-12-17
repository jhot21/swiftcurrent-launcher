#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.11"
# ///
"""Regenerates the README screenshots on the emulator: `task screenshots`. All the data is made up.

It wipes the launcher's data on the emulator and never talks to anything but an emulator.
"""

import base64
import datetime as dt
import os
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ElementTree
from dataclasses import dataclass
from pathlib import Path
from zoneinfo import ZoneInfo

HERE = Path(__file__).resolve().parent
APP = "me.jhot.swiftcurrent"
OUTPUT = HERE.parents[1] / "docs" / "images"
# The emulator stays on three-button navigation (gesture navigation crashes it headless); its bar is cut off.
NAV_BAR_PX = 126
WIDTH_PX = 540
# A day's forecast row after today's, whose graphs start only at the current hour.
LATER_DAY = r"^(?!Today)\w+day · high "
RECEIVER = f"{APP}/.debug.ScreenshotSeedReceiver"
ZONE = "America/New_York"
# The Washington Monument: a public place with NWS coverage.
LATITUDE, LONGITUDE = 38.8895, -77.0353

ACCOUNT = "swiftcurrent.shots"
CALENDARS = {"Work": 0xFF4285F4, "Family": 0xFF0B8043, "Personal": 0xFFF4511E}
ALARM_EVENT = "Design review"

CONTACT = "Alex Example"
PHONE = "+1 555-0100"
EMAIL = "alex@example.com"
ITEM = "vnd.android.cursor.item"
# (mimetype, data1, data2, data3): data3 is the text the owning app labels the row with.
CONTACT_ROWS = [
    (f"{ITEM}/name", CONTACT, None, None),
    (f"{ITEM}/phone_v2", PHONE, "2", None),
    (f"{ITEM}/email_v2", EMAIL, "1", None),
    (f"{ITEM}/vnd.org.thoughtcrime.securesms.contact", PHONE, "Signal", f"Message {PHONE}"),
    (f"{ITEM}/vnd.org.thoughtcrime.securesms.call", PHONE, "Signal", f"Signal Call {PHONE}"),
    (f"{ITEM}/vnd.org.thoughtcrime.securesms.videocall", PHONE, "Signal", f"Signal Video Call {PHONE}"),
    (f"{ITEM}/vnd.com.whatsapp.profile", "15550100@s.whatsapp.net", "WhatsApp", f"Message {PHONE}"),
    (f"{ITEM}/vnd.com.whatsapp.voip.call", "15550100@s.whatsapp.net", "WhatsApp", f"Voice call {PHONE}"),
    (f"{ITEM}/vnd.com.whatsapp.video.call", "15550100@s.whatsapp.net", "WhatsApp", f"Video call {PHONE}"),
]


@dataclass(frozen=True)
class Event:
    title: str
    calendar: str
    start: dt.datetime
    end: dt.datetime
    location: str | None = None


def events(now: dt.datetime) -> list[Event]:
    """Events after [now], in waking hours and none started while the shots are taken."""

    def on(day: dt.date, hour: int, minute: int = 0) -> dt.datetime:
        return dt.datetime(day.year, day.month, day.day, hour, minute, tzinfo=now.tzinfo)

    # The first two are a few hours from now; late in the evening or at night they wait for the morning.
    soon = now.replace(second=0, microsecond=0)
    first = soon + dt.timedelta(minutes=30 - soon.minute % 30, hours=2)
    second = first + dt.timedelta(hours=2)
    if not (first.hour >= 8 and second.hour <= 20 and second.date() == now.date()):
        morning = now.date() if now.hour < 8 else now.date() + dt.timedelta(days=1)
        first, second = on(morning, 10), on(morning, 14)

    def after(days: int) -> dt.date:
        return first.date() + dt.timedelta(days=days)

    def event(title, calendar, start, location=None):
        return Event(title, calendar, start, start + dt.timedelta(hours=1), location)

    return [
        event(ALARM_EVENT, "Work", first),
        event("Dentist", "Personal", second, "123 Example Street"),
        event("Team standup", "Work", on(after(1), 9)),
        event("Dinner with Alex", "Family", on(after(1), 18, 30), "National Mall"),
        event("Farmers market", "Family", on(after(2), 10), "Eastern Market"),
        event("Library books due", "Personal", on(after(2), 17)),
    ]


class Device:
    def __init__(self, serial: str):
        if not serial.startswith("emulator-"):
            raise ValueError(f"refusing to touch {serial!r}: emulator only")
        self.serial = serial

    def adb(self, *args: str) -> str:
        return subprocess.run(["adb", "-s", self.serial, *args], check=True, capture_output=True, text=True).stdout

    def shell(self, command: str) -> str:
        return self.adb("shell", command)

    def dump(self) -> str:
        self.shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml")
        return self.shell("cat /sdcard/ui.xml 2>/dev/null || true")

    def png(self) -> bytes:
        return subprocess.run(["adb", "-s", self.serial, "exec-out", "screencap", "-p"], check=True, capture_output=True).stdout


def nodes(xml: str) -> list[tuple[str, int, int]]:
    """Every labelled node as (text or description, centre x, centre y)."""
    if not xml.strip():
        return []
    found = []
    for node in ElementTree.fromstring(xml).iter("node"):
        label = node.get("text") or node.get("content-desc")
        if label:
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "")))
            found.append((label, (left + right) // 2, (top + bottom) // 2))
    return found


def wait_for(device, patterns: list[str], name: str, timeout: float) -> list[tuple[str, int, int]]:
    """The screen's nodes once every pattern matches one of them."""
    deadline = time.monotonic() + timeout
    while True:
        screen = nodes(device.dump())
        missing = [p for p in patterns if not any(re.search(p, label) for label, _, _ in screen)]
        if not missing:
            return screen
        if time.monotonic() >= deadline:
            raise RuntimeError(f"{name}: never saw {', '.join(missing)}")
        time.sleep(1)


def tap(device: Device, pattern: str, timeout: float = 30) -> tuple[int, int]:
    screen = wait_for(device, [pattern], "tap", timeout)
    x, y = next((x, y) for label, x, y in screen if re.search(pattern, label))
    device.shell(f"input tap {x} {y}")
    return x, y


def shoot(device, path: Path, expect: list[str], timeout: float = 30) -> None:
    """Saves the screen once it shows [expect]; the old image stays if it never does."""
    wait_for(device, expect, path.stem, timeout)
    time.sleep(2)  # let sheets and lists finish moving
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=path.parent) as directory:
        cut = Path(directory) / path.name
        subprocess.run(
            ["magick", "png:-", "-gravity", "South", "-chop", f"0x{NAV_BAR_PX}", "-resize", f"{WIDTH_PX}x",
             "-strip", str(cut)],
            input=device.png(), check=True,
        )
        os.replace(cut, path)


def tidy_status_bar(device: Device, on: bool) -> None:
    send = "am broadcast -a com.android.systemui.demo -e command"
    if not on:
        device.shell(f"{send} exit")
        return
    device.shell("settings put global sysui_demo_allowed 1")
    device.shell(f"{send} enter")
    device.shell(f"{send} notifications -e visible false")
    device.shell(f"{send} battery -e level 100 -e plugged false")
    device.shell(f"{send} network -e wifi show -e level 4 -e fully true -e mobile hide")


def home(device: Device) -> None:
    # Back closes whatever is open and does nothing on Home; the HOME key would open search there.
    for _ in range(3):
        device.shell("input keyevent BACK")
        time.sleep(1)
    wait_for(device, ["^Camera$", "^Media$"], "home", 15)


def capture(device: Device) -> None:
    image = lambda name: OUTPUT / f"{name}.png"
    alarm_line = f"^{ALARM_EVENT} ·"

    # A first fetch of the forecast can take a while.
    shoot(device, image("home"), [alarm_line, "^Camera$", "mph"], timeout=90)

    screen = wait_for(device, ["^Media$"], "folder", 15)
    y = next(y for label, _, y in screen if label == "Media")
    device.shell(f"input swipe 300 {y} 850 {y} 200")
    shoot(device, image("folder"), ["^Symfonium$", "^YT Music$"])

    home(device)
    # A touch on the letter strip at the right edge opens the list there.
    device.shell("input motionevent DOWN 1000 1510; sleep 0.3; input motionevent UP 1000 1510")
    shoot(device, image("app-list"), ["^Calendar$", "^Home Assistant$"])

    home(device)
    device.shell("input swipe 500 1900 500 900 200")
    wait_for(device, ["^Search settings$"], "search", 15)
    device.shell(f"input text {CONTACT.split()[0].lower()}")
    tap(device, "^More$")
    shoot(device, image("search"), [f"^{CONTACT}$", "^Call$", "^Signal Message$", "^WhatsApp Video$"])

    home(device)
    tap(device, alarm_line)
    shoot(device, image("agenda"), ["^Your agenda$", "^Alarm$", "^Location$"])

    home(device)
    tap(device, "^Weather:")
    shoot(device, image("weather"), ["^Weather$", "· high "], timeout=60)

    _, row = tap(device, LATER_DAY)
    wait_for(device, ["^Temperature "], "weather-day", 15)
    # Scroll the opened day to the top of the sheet, slowly enough not to fling.
    device.shell(f"input swipe 500 {row} 500 {max(row - 500, 200)} 1000")
    shoot(device, image("weather-day"), ["^Temperature "])
    home(device)


def quote(value: str) -> str:
    return "'" + value.replace("'", "'\\''") + "'"


def insert(device: Device, uri: str, **values: str | int | None) -> None:
    binds = []
    for key, value in values.items():
        if value is None:
            continue
        kind = "l" if isinstance(value, int) else "s"
        binds.append(f"--bind {quote(f'{key}:{kind}:{value}')}")
    device.shell(f"content insert --uri {quote(uri)} {' '.join(binds)}")


def last_id(device: Device, uri: str, where: str) -> int:
    rows = device.shell(f"content query --uri {quote(uri)} --projection _id --where {quote(where)}")
    ids = [int(line.rsplit("_id=", 1)[1]) for line in rows.splitlines() if "_id=" in line]
    if not ids:
        raise RuntimeError(f"nothing was inserted: {uri} {where}")
    return max(ids)


def seed_contact(device: Device) -> None:
    raw = "content://com.android.contacts/raw_contacts"
    device.shell(
        f"content delete --uri {quote(raw + '?caller_is_syncadapter=true')} --where {quote(f'account_type={ACCOUNT!r}')}"
    )
    insert(device, raw, account_type=ACCOUNT, account_name="shots")
    contact = last_id(device, raw, f"account_type={ACCOUNT!r} AND deleted=0")
    for mimetype, data1, data2, data3 in CONTACT_ROWS:
        insert(
            device, "content://com.android.contacts/data",
            raw_contact_id=contact, mimetype=mimetype, data1=data1, data2=data2, data3=data3,
        )


def seed_calendars(device: Device, now: dt.datetime) -> None:
    sync = f"caller_is_syncadapter=true&account_name={ACCOUNT}&account_type=LOCAL"
    calendars = f"content://com.android.calendar/calendars?{sync}"
    device.shell(f"content delete --uri {quote(calendars)} --where {quote(f'account_name={ACCOUNT!r}')}")
    ids = {}
    for name, color in CALENDARS.items():
        insert(
            device, calendars,
            account_name=ACCOUNT, account_type="LOCAL", name=name, calendar_displayName=name,
            calendar_color=color - (1 << 32), calendar_access_level=700, ownerAccount=ACCOUNT,
            visible=1, sync_events=1, calendar_timezone=ZONE,
        )
        ids[name] = last_id(device, calendars, f"name={name!r} AND account_name={ACCOUNT!r}")
    for event in events(now):
        insert(
            device, "content://com.android.calendar/events",
            calendar_id=ids[event.calendar], title=event.title, eventLocation=event.location,
            dtstart=int(event.start.timestamp() * 1000), dtend=int(event.end.timestamp() * 1000),
            eventTimezone=ZONE,
        )


def broadcast(device: Device, action: str, extra: str, value: str) -> None:
    out = device.shell(
        f"am broadcast --include-stopped-packages -n {RECEIVER} -a {APP}.debug.{action} --es {extra} {quote(value)}"
    )
    if "result=-1" not in out:
        raise RuntimeError(f"{action} failed: {out.strip()} (see adb logcat -s ScreenshotSeed)")


def mock_location(device: Device) -> None:
    device.shell("appops set com.android.shell android:mock_location allow")
    device.shell("cmd location set-location-enabled true")
    device.shell("cmd location providers add-test-provider network")
    device.shell("cmd location providers set-test-provider-enabled network true")
    device.shell(f"cmd location providers set-test-provider-location network --location {LATITUDE},{LONGITUDE}")


def setup(device: Device) -> None:
    device.shell(f"cmd alarm set-timezone {ZONE}")
    device.shell("cmd uimode night yes")
    device.shell(f"pm clear {APP}")
    for permission in ("READ_CONTACTS", "READ_CALENDAR", "ACCESS_COARSE_LOCATION", "CALL_PHONE", "POST_NOTIFICATIONS"):
        device.shell(f"pm grant {APP} android.permission.{permission}")
    seed_contact(device)
    now = dt.datetime.now(ZoneInfo(ZONE))
    seed_calendars(device, now)
    layout = base64.b64encode((HERE / "layout.json").read_bytes()).decode()
    broadcast(device, "SEED_LAYOUT", "layout", layout)
    broadcast(device, "SEED_ALARM", "title", ALARM_EVENT)
    mock_location(device)
    device.shell(f"cmd package set-home-activity {APP}/.HomeActivity")
    # The system restarts the home app the moment its data is cleared, and it keeps what it loaded then.
    device.shell(f"am force-stop {APP}")
    # Not the HOME key: on Home it opens search.
    device.shell(f"am start -W -n {APP}/.HomeActivity")


def main(argv: list[str]) -> int:
    device = Device(argv[1] if len(argv) > 1 else "emulator-5554")
    setup(device)
    tidy_status_bar(device, True)
    try:
        capture(device)
    finally:
        tidy_status_bar(device, False)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
