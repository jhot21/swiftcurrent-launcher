import datetime as dt
import unittest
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

    def test_events_cover_three_calendars_a_location_and_the_alarm(self):
        events = capture.events(dt.datetime(2026, 3, 2, 9, 0, tzinfo=ZONE))
        self.assertEqual(set(capture.CALENDARS), {e.calendar for e in events})
        self.assertEqual(3, len(set(capture.CALENDARS.values())))
        self.assertTrue(any(e.location for e in events))
        self.assertEqual(capture.ALARM_EVENT, min(events, key=lambda e: e.start).title)

    def test_refuses_non_emulator_serial(self):
        for serial in ("192.168.0.2:5555", "ABC123", ""):
            with self.assertRaises(ValueError):
                capture.Device(serial)


if __name__ == "__main__":
    unittest.main()
