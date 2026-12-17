#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.11"
# ///
"""Regenerates the README screenshots on the emulator: `task screenshots`. All the data is made up.

It wipes the launcher's data on the emulator and never talks to anything but an emulator.
"""

import base64
import datetime as dt
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path
from zoneinfo import ZoneInfo

HERE = Path(__file__).resolve().parent
APP = "me.jhot.swiftcurrent"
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
    """Events around [now], all far enough ahead that none has started while the shots are taken."""
    soon = now.replace(second=0, microsecond=0)
    soon += dt.timedelta(minutes=30 - soon.minute % 30)

    def later(hours: int) -> dt.datetime:
        return soon + dt.timedelta(hours=hours)

    def on(days: int, hour: int, minute: int = 0) -> dt.datetime:
        day = now.date() + dt.timedelta(days=days)
        return dt.datetime(day.year, day.month, day.day, hour, minute, tzinfo=now.tzinfo)

    def event(title, calendar, start, location=None):
        return Event(title, calendar, start, start + dt.timedelta(hours=1), location)

    return [
        event(ALARM_EVENT, "Work", later(2)),
        event("Dentist", "Personal", later(4), "123 Example Street"),
        event("Team standup", "Work", on(2, 9)),
        event("Dinner with Alex", "Family", on(2, 18, 30), "National Mall"),
        event("Farmers market", "Family", on(3, 10), "Eastern Market"),
        event("Library books due", "Personal", on(3, 17)),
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
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
