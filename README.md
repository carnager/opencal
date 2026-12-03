# OpenCal

A fast, readable calendar for Android, built around a week view that fits a phone.

- **Week view as tiles.** Seven days in a 2×4 grid (4×2 in landscape) instead of seven thin columns,
  so titles are readable. Rows grow with the busier of their two days. The eighth tile is the month,
  with the week marked; tapping a date jumps there.
- **Month, day and agenda views.** Swipe sideways to move through time; in the week view, swipe up or down
  for the next or previous month. Tap a day to open it. The day view fits the
  whole day on screen (at least 8 to 20, wider when events need it) instead of scrolling. There's no bottom bar
  taking up room; the view menu at the top also has the agenda and the settings. The bar can be
  switched back on in settings.
- **Uses the phone's own calendar store.** Google, Exchange, and CalDAV through DAVx⁵ all show up
  without an account of its own. Local calendars can be created, and deleted again, in settings.
- **Calendar subscriptions.** Subscribe to iCalendar feeds (.ics): paste the address, scan a QR
  code, open a `webcal://` link, or share an address with OpenCal. Each feed becomes a read-only
  calendar that refreshes every few hours over the network (and when the app opens, if it's
  stale), and unsubscribing removes it with all its events. This is the only thing the app goes
  online for. Each subscription can have its own reminders: as the feed sets them (`VALARM`), a
  fixed time before, or "the day before at 18:00" / "on the day at 8:00".
- **Full editing.** All-day and timed events, repeats, several reminders, place and notes. For a
  recurring event, you can change or delete only that occurrence, that occurrence and all following
  ones, or the whole series.
- **Works with other apps.** "Add to calendar" from mail, browsers and booking apps opens the
  editor filled in; links to an event or a date open it. Opening or sharing an `.ics` file (an
  invite, say) puts a single event in the editor to check and save, and offers several for
  import into a calendar of your choice. Events can be shared as text from their sheet.
- **Reminders.** The app shows the calendar provider's reminders as notifications, with
  snooze (exactly 10 minutes), dismiss and map buttons; tapping one opens the event. Switch this off
  in settings if another calendar app already shows them.
- **Widgets.** A week widget, which shows the tiles on the home screen with ‹ › to change week, +
  for a new event, and a tap on a day to open it. An agenda widget lists what's coming up. Both
  follow calendar changes and the wallpaper's colours.
- **English and German.** The language can be set per app in Android's settings.
- **Search, dark mode, Material You colours, Manrope as the typeface.**

## Build

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # R8-shrunk, ~3 MB; signed with the debug key for now
```

Requires the Android SDK (compileSdk 37, minSdk 30).

## Notes on the calendar provider

The system calendar provider mishandles recurring events that have no `_sync_id`, which covers local
events and ones not yet uploaded:

- After an exception is inserted, every occurrence of the series disappears.
- `EXDATE` is ignored.
- A series is only re-expanded when an update carries `DTSTART`, `DURATION` and `RRULE` together.

So for such series, "only this occurrence" splits the series around that occurrence. Synced
series use proper exceptions, which their sync adapter uploads. See `CalendarRepository`.

Subscribed feeds avoid the same traps: every event gets its UID as `_sync_id`, so left-out
occurrences (`EXDATE`) and changed ones (`RECURRENCE-ID`) are written as exceptions of their series.
See `subscribe/Subscriptions.kt`.

## License

OpenCal is free software: you can redistribute it and/or modify it under the terms of the GNU
General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. See `LICENSE`.

Manrope is licensed under the SIL Open Font License (see `MANROPE-LICENSE.txt`).
