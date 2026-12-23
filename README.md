<h1 align="center">xrncal for Android</h1>

A calendar for Android phones that looks and works like One Calendar's phone app, syncs over
CalDAV, and shows the Vietnamese lunar date on every day. It is the phone side of
[xrncal](https://github.com/Xernnn/xrncal-desktop), the laptop calendar: both read the same
calendars from the same CalDAV server, so an event made on one shows on the other. Kotlin and
Jetpack Compose, minimum Android 12.

**Status:** in daily use: since 1.0.0 (26 Nov 2026) it has replaced One Calendar on the owner's
phone, 1.1 brought the agenda widget's day chips, and 1.2.0 brought "This and following" edits,
a sync that can no longer empty the phone, and reminders that ring on time when the server is slow;
1.2.1 shows every all-day event in the week and day views, and 1.2.2 shows every year the
calendars hold, as the laptop does, not only the last three, in every view and in search, and
moves a series' weekdays and end with it as the laptop does.
[docs/spec.md](docs/spec.md) says what each phase holds, what is left for later, and which of One
Calendar's layouts it copies.

## What it does

- **Month**, **List**, **Week**, **Day** and **Year** views, swiped between periods, under One
  Calendar's top bar (the period and its subtitle, `+`, the calendar **filter**, Today) and
  drawer; tapping the title, or holding Today, **jumps to any month** of a hundred years either
  way; a **wallpaper** behind every view (the laptop's four, or one from the gallery) with
  see-through bars and grid.
- The month fills each day with one-line chips and counts the rest ("24+2"); tapping a day opens
  One Calendar's day pop-up. Week and day open at the day's start, at the hour size chosen, with
  an optional **second time zone** in the gutter; a crowded all-day row shuts at three lines with
  "+N" per day and opens on a tap. The list keeps going as you scroll, either way, past empty months to the next event. The year tints each day in its busiest calendar's colour.
- The **lunar date** (âm lịch) on each day of the month, in the headers, the year and the
  editor, worked out on the phone by the same method as the laptop app; mùng 1 and rằm carry the
  laptop's moon chips (○ 1/10, ● 15/10).
- The **weather** beside each coming day of the list (picture, high and low), when the owner's own
  weather app is on the phone. Only an app signed with the same key can read it, so a build of
  your own shows none, and xrncal itself never asks the internet for weather.
- **xrncal's own look** over One Calendar's layout: the laptop's accent and today red, its week
  header (the weekday over the date, today's on a filled circle, the weekend named in red), and
  the hours as numbers only (08, 09 … 23).
- **Events** open straight into the editor: emoji, title and place suggestions and
  dates typed into a new event's title (all as the laptop does), calendar and **event colour**,
  all-day, start and end in any time zone, One Calendar's compact repeat form (monthly on the
  date, the nth weekday or the last), reminders,
  description; **hold and drag** an event to move it in the week, day and month views, by its
  bottom edge to end it later or sooner, or between the all-day strip and the hours (Undo after); **templates** (Save as template keeps an event, and a new one's Template row starts from it); Copy, Share as text (title, date, time, place, for a chat) or as .ics, Delete
  with Undo. One date of a repeating event, that date and
  the ones after it, or all.
- **Colours**: One Calendar's palette; a calendar's colour is written to the server, so the
  laptop shows it too.
- **Reminders** as notifications at their minute (exact alarms) with Open, Snooze (some minutes, or until the event starts), and
  Join when the event has a meeting link (set on the laptop; a row of the editor opens it too), set again
  after every sync and after a reboot, each calendar on a **notification channel** of its own, so
  Android's settings can make one ring through and keep another silent. As in One Calendar, an
  event rings only for its own reminders; the defaults fill in new events. One swiped away or
  opened here is gone from the laptop app too, and one dismissed there from the phone; the event's
  later reminders still ring.
- **Alarms** for timed events, which ring in the owner's clock app on the phone, the watch or both,
  and one suggested the evening before for a morning that has none (`docs/spec.md`, "Alarms"; hidden
  in builds signed with another key).
- **Widgets**: an agenda of the next 7, 14 or 30 days with their events as chips of their
  calendar's colour and a "+" for a new event;
  a month and the date icon.
- **The app's icon**, held down: New event, Search and Today.
- **Holiday calendars**: Vietnam's public and lunar holidays and a few international days,
  worked out on the phone.
- **Search** with One Calendar's Future and Past tabs, accents ignored; **Options** laid out as
  One Calendar's.
- **Other apps**: "Add to calendar" in Gmail, a browser or Messages opens the editor on a new
  event, filled in and saved only on ✓; an **.ics file** opens its event the same way, or imports
  several into a calendar (skipping those already there); a clock widget's "open the calendar
  at this time" opens that day. An event's **place** opens in the maps app, from the editor or
  the day pop-up, and the **addresses in its description** (web, mail and phone numbers written as
  links, nothing else) open from rows under it, each showing where it goes.

## Sync

One CalDAV account (any server; tested against Radicale 3.9.3) and one calendar on the phone that
never leaves it. The app finds the calendars from the server's address (`/.well-known/caldav`,
then the principal's calendar home), keeps each event's iCalendar text as the server sent it, and
sends changes back with `If-Match`, so it never writes over an edit made elsewhere: that becomes a
conflict to settle with "Keep mine" or "Keep theirs". It works offline and sends what changed when
the server is back; a dot beside the title says changes wait to be sent (or, in the warning
colour, that the last sync failed). Only a real calendar list removes a calendar: one the server refuses, or one
that would remove them all, fails the sync instead, and a calendar holding unsent changes stays.
Sync runs on opening the app, after each change and every 30 minutes in the background (Options
sets the interval). A calendar colour picked on the phone is written to the server as Apple's
`calendar-color` (PROPPATCH), which the laptop reads too. The password is kept sealed with an
Android Keystore key. The address is https, on the internet or through a VPN: from Android 17
a server on the Wi-Fi's own addresses (192.168.x, 10.x) needs the local-network permission,
which the app doesn't ask for.

**Subscriptions**: a calendar published as a link (`webcal://` or an https `.ics`), added in
Accounts, is a read-only calendar on the phone, fetched again every six hours with the sync and on
Sync now, as on the laptop (each device subscribes itself; the server doesn't hold them), after
the server's calendars so a slow feed never holds up a change. They sync without an account too.

xrncal on the laptop and this app agree on what they write: events in their own time zone with a
`VTIMEZONE`, reminders as `VALARM`s (as in One Calendar, an event without one never rings; the
default reminders only fill in a new event's), and everything another program wrote kept as it
was.

## Build and test

```sh
./gradlew :domain:test              # iCalendar, recurrence, lunar dates, holidays, reminders, layouts, typed dates, suggestions
./gradlew :app:testDebugUnitTest    # sync against a real Radicale, reminders, the manifest
./gradlew :app:assembleDebug
```

The sync tests start Radicale 3.9.3 on a free port with a throwaway folder and a made-up user,
and are skipped when it isn't installed: `python3 -m venv <dir> && <dir>/bin/pip install
radicale==3.9.3`, then run the tests with `XRNCAL_RADICALE=<dir>/bin/radicale` (or have
`radicale` on the `PATH`). CI does this on every push.

The domain tests carry the laptop app's own test vectors (lunar dates, anniversaries, all-day
ends, reminders, recurrence limits, summer-time changes, a series split for "This and following"),
so both apps answer the same. The widget tests run Robolectric offline, on an Android jar Gradle
resolves and caches like any other dependency.

`app/src/debug/.../ui/Previews.kt` draws every screen from made-up calendars without a phone:
`android preview render "?:app" --fqn=com.xern.xrncal.ui.PreviewsKt.MonthPreview -o <folder>`.

Release builds are signed with the owner's key, read from `../xrn-signing.properties` beside the
repository; elsewhere a debug build uses the machine's debug key.

## Credits

- [lib-recur](https://github.com/dmfs/lib-recur) (Apache-2.0) expands recurrence rules.
- [OkHttp](https://square.github.io/okhttp/) (Apache-2.0) carries the CalDAV requests.
- MiSans by Xiaomi is the font.
- The numbers are a font of their own, `xrn_hand.ttf`, drawn for the xrn apps.
- The four wallpapers are the laptop app's: photos from [Unsplash](https://unsplash.com) (ids
  photo-1506703719100-a0f3a48c0f86, -1448375240586-882707db888b, -1518495973542-4542c06a5843 and
  -1519501025264-65ba15a82390), used under the Unsplash License, not this repository's MIT licence.
- The lunar calendar follows Hồ Ngọc Đức's astronomical method.
- The layout follows One Calendar by Code Spark; none of its name, logo or artwork is used.

## Docs

- [docs/spec.md](docs/spec.md): each phase's scope, the One Calendar layouts copied, the data
  model, sync and reminders.

## License

MIT, see [LICENSE](LICENSE).
