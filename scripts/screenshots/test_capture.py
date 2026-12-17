import datetime as dt
import re
import tempfile
import unittest
from pathlib import Path
from zoneinfo import ZoneInfo

import capture

ZONE = ZoneInfo(capture.ZONE)


class SetupTest(unittest.TestCase):
    def test_event_times_are_all_future(self):
        late = dt.datetime(2026, 3, 7, 23, 50, tzinfo=ZONE)  # the night before a clock change
        events = capture.events(late)
        for event in events:
            self.assertGreater(event.start, late + dt.timedelta(minutes=30), event.title)
            self.assertGreater(event.end, event.start, event.title)

    def test_events_fall_in_waking_hours_whenever_it_runs(self):
        for minutes in range(0, 24 * 60, 10):
            now = dt.datetime(2026, 3, 2, tzinfo=ZONE) + dt.timedelta(minutes=minutes)
            events = capture.events(now)
            for event in events:
                self.assertTrue(8 <= event.start.hour <= 20, f"{now:%H:%M}: {event.title} at {event.start:%H:%M}")
                self.assertGreater(event.start, now + dt.timedelta(minutes=30), f"{now:%H:%M}: {event.title}")
            self.assertEqual(capture.ALARM_EVENT, min(events, key=lambda e: e.start).title, f"{now:%H:%M}")

    def test_events_cover_three_calendars_a_location_and_the_alarm(self):
        events = capture.events(dt.datetime(2026, 3, 2, 9, 0, tzinfo=ZONE))
        self.assertEqual(set(capture.CALENDARS), {e.calendar for e in events})
        self.assertEqual(3, len(set(capture.CALENDARS.values())))
        self.assertTrue(any(e.location for e in events))
        self.assertEqual(capture.ALARM_EVENT, min(events, key=lambda e: e.start).title)

    def test_refuses_non_emulator_serial(self):
        for serial in ("192.168.X.X:5555", "ABC123", ""):
            with self.assertRaises(ValueError):
                capture.Device(serial)

    def test_missing_text_keeps_old_image(self):
        class Blank:
            def dump(self):
                return "<hierarchy/>"

        with tempfile.TemporaryDirectory() as directory:
            image = Path(directory) / "home.png"
            image.write_bytes(b"old")
            with self.assertRaisesRegex(RuntimeError, "home.*Camera"):
                capture.shoot(Blank(), image, ["Camera"], timeout=0)
            self.assertEqual(b"old", image.read_bytes())

    def test_the_opened_day_is_never_today(self):
        rows = ["Today · high 45°", "Tonight · low 31°", "Friday Night · low 30°", "Friday · high 50°"]
        self.assertEqual(["Friday · high 50°"], [r for r in rows if re.search(capture.LATER_DAY, r)])


if __name__ == "__main__":
    unittest.main()
