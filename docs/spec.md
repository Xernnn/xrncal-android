# xrncal for Android: spec

A native calendar for the phone (Kotlin, Jetpack Compose, minimum Android 12). It is the phone
side of xrncal, the laptop calendar (`xrncal-desktop`, Electron), and like it is made to look and
work like **One Calendar** by Code Spark, here its Android phone app. It syncs over CalDAV, the
same way the laptop app does, so both show the same calendars from the same server, and adds the
Vietnamese lunar date to every day.

Phase 1 (0.1.0) made an app to use every day instead of One Calendar on the phone. Phase 2 ("Phase
2: close the gap" below) brings it close to both One Calendar's phone app and the owner's laptop
xrncal: their look (a wallpaper under see-through views), One Calendar's top bar, filter, year
view and editor, the laptop's colours, second time zone, emoji and typed dates, widgets, and
reminders the way One Calendar has them. Where phase 2 changes a phase 1 rule, the phase 2
section says so and wins.

Status: 1.0.0 (26 Nov 2026) replaced One Calendar on the owner's phone; 1.1 redesigned the agenda
widget (item 12). After 1.1.1: "This and following events" (item 8), a calendar list that can
no longer empty the phone (Sync 2), an edit during a sync that no longer cancels it, reminders
that wait 5 seconds at most for their sync, and the Autostart and Battery rows (Reminders,
Options item 11).

## Phase 1: in and out

In:

- One CalDAV account (any server; tested against Radicale 3.9.3) and one local calendar on the
  phone that never leaves it.
- Month (the default), List, Week and Day views; swipe between periods; Today; the drawer with
  views, calendars (colour, on/off) and holiday calendars; search.
- The Vietnamese lunar date on every month cell, in each day header and in the event detail.
- Event detail; create, edit and delete; all-day; start and end with a time zone; calendar;
  repeat (the common rules and custom ones); reminders; location; notes. One date of a series or
  the whole series.
- Reminders as notifications at their minute (exact alarms), set again after every sync, every
  change and a reboot; tapping one opens the event.
- Sync on open, after every change, and every 30 minutes in the background; offline changes kept
  and sent later; conflicts shown, never overwritten.
- Settings: the account, week start, default view, default reminders, default event length,
  12/24-hour clock (following the phone by default), week numbers, lunar dates. The theme follows
  the phone (light or dark).

Out of phase 1 (phase 2 or later):

- Home-screen widgets (One Calendar has month, agenda and date widgets).
- Year view (One Calendar has one: 12 mini-months, 3 across).
- One Calendar's colour filter button; here the drawer's calendar switches do that job.
- Google and Microsoft accounts (the owner has none on the phone), invitations and guests.
- Editing the lunar-anniversary rule: the laptop app writes each year's date as an ordinary
  event, which the phone shows like any other.
- "This and following" edits of a series (phase 1 has this date and all dates).
- Moving an event by dragging (since December 2026: item 4), pinch zoom of the time
  grid, a jump-to-date picker.
- Changing a calendar's colour or name, or making calendars on the server.
- Import and export of .ics files, sharing an event.

## The One Calendar phone layouts being copied

From its public Play listing screenshots (2021, Android phone and tablet), its website and help
pages, its feature-request board and Play reviews. Its name, logo and artwork stay out.

**Top bar.** Flat, the same colour as the weekday row (light grey in light, dark grey in dark): the
menu button, the period's name left-aligned in large regular type ("September"; the year is added
here when it isn't this year), then on the right `+` (new event) and the Today button, a calendar
glyph with today's day number in it. One Calendar's third icon, a colour filter, is left for
phase 2. There is no floating add button and no bottom bar.

**Drawer** (from the left, by the menu button or a swipe from the edge): the views List, Day,
Week, Month, Year (the owner's order, 2026-12-15; the selected one highlighted in a light accent tint), then Search and Sync, then
Settings. One Calendar's drawer holds no calendar list (its colour filter does that); the brief
for this app asks for one, so below the views come the calendars, each with its colour and a
switch, grouped by account (the server's name, then "Phone"), and the holiday calendars.

**Month view** (the default).

- A narrow column of ISO week numbers on the left (can be turned off), the weekday row above
  ("Mon Tue …", short names, left-aligned in their columns).
- Rows share the height equally; thin horizontal lines between weeks, one vertical line after the
  week numbers, none between days.
- The day number at the top-left of each cell; days of other months in light grey.
- **Today**: the number bold and red, the cell a faint tint.
- **The lunar date** (this app's addition, as on the laptop): small, at the top-right of each
  cell. `1/8` on the first of a lunar month, `15/8` at the full moon, otherwise the day.
- **Events** as chips filled with the calendar's colour, title only (no time on the phone), each
  two lines tall, full cell width, with small corners. Events spanning days (and all-day events
  over several days) are one continuous one-line bar across the days, on the top lines of the
  row, continued on the next row past the end of the week.
- A cell with more than fits shows `+N` beside its day number.
- **Tapping a day** opens a pop-up over the month listing that day's events (with the day's date
  and lunar date); tapping an event there opens it; `+` in it starts an event on that day.
- Swipe left and right between months (no vertical scroll).

**List view.** A compact month pinned at the top (week numbers, one-letter weekdays, the dates,
and above each date thin bars in its events' colours; multi-day events as one bar across the
dates; today red), and below it one continuous list of the days that have events: a day header
("24 FRIDAY", today's in red, with the lunar date), a month header ("OCTOBER") when the month
changes, and each event as a full-width card filled with its calendar's colour: title, then
"16:00 – 17:00" and the location. A day's events are one block with thin dividers. Empty days are
left out. Beside the lunar date each day from today on has its weather when xrnwea, the owner's
weather app, is on the phone: the picture, the high and the low, read from it each time the
calendar comes to the front (1.9.0). Without that app nothing is there and nothing is asked. The
list keeps going either way, as One Calendar's agenda does: it reads six months
from the date it opens at and the six before, then six more at whichever end comes within ten
rows of the screen. An end whose last six months had no events reads on to the next day with
events further out (looked for a year out, then two, four and so on), so an empty half-year
doesn't end it; it stops where there is none (the past before the first event), and goes no
further than a hundred years (until 1.2.2 the list ended six months on; until 1.3.0 an empty
half-year ended it). Tapping a date in the pinned month brings the list to it, every time (until
1.8.0 a second tap on the same date did nothing), scrolled there when its days are read and read
anew from it when not; Today to today. Swiping the pinned month brings the list to that month's
first day (today in this month). As the list is scrolled, the pinned month and the title follow
the month at its top (1.8.0). It opens on its date (until 1.8.0 it could open at the end of what
it had read: the list held only its blank foot before the days came, and kept that in view). An
event held and dragged onto a date of the pinned month moves there by whole days, as in the month
view (the date under the finger outlined; a timed event asks Move here or Copy here); let go
elsewhere, it stays.

**Week view.** One Calendar's phone app has week styles not shown in any public screenshot; its
Windows app and reviews show a seven-day time grid with the all-day row on top and the hours on
the left. That is what this app draws: seven columns from the chosen first day of the week, a
header with each day's weekday, number and lunar date, the all-day row, and the hour grid.
One Calendar has no 3-day view, so neither has this app.

**The all-day row** (week and day): a span is one bar across its days, each event on the first
line free. Up to three lines it shows them all. Past three it shuts at three lines, Google
Calendar's way: a day with more keeps two bars and `+N` on the third line (the events of that day
left out), the other days keep all three, and a chevron sits in the gutter. A tap on `+N`, on the
chevron or anywhere on the row opens it: every line, up to eight, then it scrolls within itself
with half of the ninth showing, so the hours keep most of the screen on a phone (the laptop's
row, on a bigger screen, opens to ten). Opened stays opened from page to page and between week
and day until it is tapped shut. From 2026-12-01 until round 8 it showed up to ten lines, which
on a busy week left a few hours of the grid; before that, three lines and `+N` with no way to
open it. One Calendar's help says nothing about a crowded row.

**Day view.** One day's time grid: hour labels on the left, the all-day row on top, events side
by side where they overlap, a line at the current time. Swipe left and right between days.

Every view swipes a hundred years either way of where it opened (up to 1.2.2 the day view went
only 1,200 days, three years and four months, so it fell short of calendars begun in 2023,
a little more of them each day).

**Event detail.** One Calendar opens its editor straight from an event; the brief asks for a
detail view, so this app shows one first: an app bar in the calendar's colour with back, edit and
a menu (delete), then the title, the date and time (with its zone when it isn't the phone's),
the lunar date, the repeat rule, the reminders, the calendar, the location and the notes.

**Editor.** (How it looks since 1.11.0 is under phase 2, item 9.) Its fields:

1. Subject.
2. Calendar (its colour and name; read-only calendars aren't offered).
3. All day (a switch).
4. Start: date, time, and a globe button for the time zone.
5. End: the same.
6. Repeat (a switch; on, it opens the choices: every day, weekdays, every week, every month,
   every year, or custom: every N days/weeks/months/years, on which weekdays, monthly on the
   date, the nth weekday or the last weekday, ending never, on a date or after N times).
7. Location.
8. Reminders (One Calendar allows one; this app keeps a list, as the laptop app does).
9. Notes.

A new event starts at the next whole hour, as long as Settings says (an hour unless changed),
in the default calendar, with the default reminder. One Calendar's PEOPLE tab (guests) is out.
Editing or deleting a date of a repeating event asks "This event" or "All events" first, so the
editor opens on that date's fields or the series'. One date of a series stays in its calendar.

**Look.** One Calendar's default light theme (#F5F5F5 bars, white page) and dark theme (#202125
page, #36373B bars); calendar colours drawn as solid fills with white text (dark text on a light
colour). On top of that, the xrn family's: MiSans VF for every text with handwritten numbers
(`xrn_hand.ttf`, a font of its own), xrncal's tile as the app icon and, top left, as the menu
button, light and dark following the phone, and (since xrncal's touches, below) the laptop
xrncal's accent and today red. Figures and short
labels only: no hints, explanations, empty-state sentences or legends.

## Data model

Everything is kept in Room on the phone; the server is a copy of the calendars, not the store
the screens read.

- **calendars**: id (the collection URL for CalDAV, `local:<uuid>` for the phone's own,
  `feed:<uuid>` for a subscription), account (`caldav`, `local` or `feed`), name, colour (the
  server's `calendar-color`, else one from the palette), read-only (no `write` in
  `current-user-privilege-set`; always for a subscription), shown (the drawer switch), sync state
  (ctag, sync-token; a subscription's ctag is the SHA-1 of its last copy and its sync-token the
  ETag and Last-Modified its host gave with it), the last error, and a
  subscription's link and last fetch (schema 3: `feedUrl`, `refreshedAt`).
- **resources**: one per calendar object resource: its local id, calendar, href and ETag on the
  server, **its iCalendar text as the server sent it (or as edited here)**, and columns worked out
  from it for finding it: UID, title, the span its dates can fall in (open-ended for an endless
  series), whether it repeats, its folded words for search. Sync state: dirty (to send), deleted
  (to delete on the server), a problem (conflict, gone from the server, refused) with the server's
  copy for a conflict, a version that counts local changes. Of an event over 1.9 MB of text (a photo
  or a PDF inside it), which Android couldn't read back, only its server's address and version are
  kept. It shows nowhere; Accounts counts such events ("2 too large") at the end of the account's
  line and a subscription's, until the server has a smaller one or none.

Keeping the text whole is what lets an edit here change only what it means to: the app parses
the resource, changes the properties it models, and writes it back with everything else (guests,
categories, alarms it can't show, X- properties of other programs) as it was.

The screens ask for occurrences between two days: the resources of the shown calendars whose span
meets the range are parsed (and kept parsed while they don't change), and expanded in the phone's
zone. The holiday calendars are worked out on the phone (`domain/Holidays.kt`) and never stored.

## iCalendar

`domain/ical`: a parser and writer for the whole of RFC 5545's syntax (line folding at 75 octets,
parameters, TEXT escapes), keeping every component and property it reads. On top of it:

- DTSTART/DTEND/DURATION as dates, UTC times, zoned times (TZID) and floating times. A TZID is read
  from the zone database when it is an IANA name, a Windows name ("W. Europe Standard Time") or an
  IANA name with a prefix; else from the file's own VTIMEZONE; else in the phone's zone.
- Events are written in their own zone with a VTIMEZONE worked out from the zone database (the
  laptop app's rule: today's yearly rule as an RRULE, earlier changes listed).
- RRULE, RDATE, EXDATE; overrides by RECURRENCE-ID (moved or cancelled dates); an override whose
  series isn't in the resource shows on its own. An override of a date its series doesn't have
  (past its UNTIL or COUNT, as "delete this and following" elsewhere could leave one, or a date
  its rule no longer makes) isn't shown, as on the laptop; one of a rule this app won't expand
  still is.
- VALARM: alarms counted back from the start are reminders. An event with none never rings
  (phase 2; phase 1 applied the defaults). The "none" marker other calendars write (an
  `ACTION:NONE` alarm at a fixed time in 1976) is read as none and no longer written. Alarms this
  app can't show are kept.
- COLOR (RFC 7986): an event's own colour, a hex value (phase 2).

**Recurrence** uses `org.dmfs:lib-recur` 0.17.1 (Apache-2.0): maintained, pure Java with no
Android dependence, the whole of RFC 5545's RRULE (BYSETPOS, BYWEEKNO, BYYEARDAY…), and a
fast-forward that jumps to the range without walking every date before it. The laptop app's
bounded-rrule.ts limits are kept on top of it: rules more often than daily, with more than 24
times a day, or longer than 512 characters are not expanded (the first date shows alone); the
walk is metered per series and per calendar, a calendar yields at most 50,000 dates per query,
and no date is looked for more than a year before the range. Series are expanded on wall-clock
time and each date turned into an instant in the event's zone, so a weekly 09:00 stays at 09:00
across summer time. lib-recur always counts DTSTART as the first date, as RFC 5545 says (the
laptop's rrule.js leaves it out when the rule wouldn't produce it).

## Sync (CalDAV)

All server work runs in `SyncEngine`, which switches to an injected IO dispatcher whoever calls
it, under one mutex.

1. **Discovery** (Settings, signing in): the address as given; if no calendars are there,
   `current-user-principal` from it, or from `/.well-known/caldav`; then `calendar-home-set`.
   The calendar home is stored.
2. **Calendars**: one PROPFIND (Depth 1) on the home: display name, Apple `calendar-color`,
   `getctag`, privileges, resource type and supported components. Collections that hold events
   are calendars; new ones show, gone ones are removed with their events. Only a real listing
   removes anything: any answer but a multistatus fails the sync, and so does a listing that would
   remove every calendar at once (none listed, or in a sync none of those known; signing in again
   takes a new server's). A gone calendar holding a change not yet sent or a conflict stays until
   that is settled (up to 1.1.1, a 403, 404 or empty listing removed every calendar, unsent
   edits included, and the sync still said it went through).
   The same answer carries the **event templates**, shared with the laptop as a property of the home
   (`event-templates`, namespace `https://github.com/Xernnn/xrncal`): one line a template, saved or
   deleted, with when. The phone merges them into its own, the later one winning, and writes the
   list back with PROPPATCH when the server's differs; the format and the rules are in
   `TemplateSync.kt`. A server that refuses the property leaves the templates on the phone, and
   nothing about them fails a sync. The **dismissed reminders** come the same way, in a property of
   their own, `dismissed-reminders` (Reminders, "Dismissed on one, gone on both").
3. **Push** each calendar's changes first: a new resource is PUT to `<calendar>/<name>.ics` with
   `If-None-Match: *`, a changed one with `If-Match: <etag>`, a deleted one is DELETEd with
   `If-Match`. A 412 on a PUT first reads the server's copy: when it reads the same as what is
   sent (every event's title, place, notes, times and zone, rule, RDATEs and EXDATEs, colour,
   link, reminders and guests, each changed date's too; not the text, which Radicale writes back
   in its own order with the push's new DTSTAMP), the earlier PUT went through and only its
   answer was lost, so it is marked sent. Any other 412 marks the resource as a conflict: it is not sent again until the owner
   picks "Keep mine" (sent again without the condition) or "Keep theirs" (the server's copy
   taken); the event shows a mark and Settings lists every conflict. A refusal (400, 403, 415…)
   is kept the same way with the server's answer. A move to another calendar is a PUT there and
   then a DELETE of the old resource.
4. **Pull** a calendar only when its ctag changed or this sync sent something: a
   `sync-collection` REPORT with the stored sync-token gives the changed and removed hrefs
   (an empty token the first time); a server without it, or one that refuses the token, is
   compared by listing every resource's ETag instead, and so is a calendar whose answer the
   server cut short (RFC 6578 3.6: a 507 for the collection itself), keeping the token of the
   part listed. Changed resources are fetched with `calendar-multiget` (100 at a time), each
   batch stored in one step, so the open views read again once per batch rather than once per
   event (8,000 times over a first sync). A resource changed here and not yet sent is never
   overwritten by a pull, and one deleted on the server while changed here becomes a conflict.
   A listing that isn't a multistatus removes nothing. (The laptop app found that asking Radicale
   for the sync-token on every PROPFIND costs seconds on a large calendar, so the token is read
   only from the REPORT, and only when the ctag says something changed.)
5. **Names**: a resource is named after its UID where a server takes that as a path; a UID with
   `: ' " * ? , / \ < > | # %`, a control character, a leading dot or more than 180 bytes (which
   Radicale refuses) is named after its SHA-256 instead, as on the laptop.
6. **Read-only** calendars can't be chosen in the editor, and their events have no edit or delete.
7. **When**: on opening the app (once: onResume asks, the start itself doesn't), two seconds after a change, every 30 minutes in the background
   (WorkManager, with a network), and once after a reboot. Android refusing the app the network
   in the background is waited out, not shown as the server being down.
8. **The login** (address, user name, password) lives in Settings; the password is sealed with
   AES-GCM under an Android Keystore key, never in plain preferences. Plain `http://` is allowed
   only to the machine itself and an emulator's host, in debug builds.

## Subscriptions (webcal / .ics links)

As the laptop has them since its migration 017: a calendar subscribed to by link, a published
.ics feed (a school timetable, a team's fixtures, a calendar shared as a link). Each phone and
laptop subscribes itself; nothing about subscriptions goes to the CalDAV server.

- **Adding**, in Accounts' Subscriptions: the link (`webcal://`, `webcals://` or `https://`, or an
  address with none, all fetched over https; plain http is refused, as Android refuses it to the
  app, and so is any other kind of link) and a name (else the feed's `X-WR-CALNAME`, else the
  host). The feed is fetched and read before anything is made, so a wrong link says why ("Answered
  404", "Not a calendar", "Not reachable", "Too large": over 5 MB, the laptop's cap) and leaves
  nothing behind. It becomes a read-only calendar in the laptop's subscription colour (#9b6dd8),
  listed under Subscriptions in the filter.
- **Its events**: each UID's VEVENTs (a series and its changed dates) are one resource, with the
  VTIMEZONEs they name, under an id made from the calendar and the UID (`feed-<uuid3>`), the same
  at every refresh, so a reminder already rung or an event open stays itself. An event without a
  UID is known by its title and first day; one without a start is left out. They show, search
  and ring (by their own VALARMs, as any event) like the others, and can't be edited.
- **Refreshing**: with the sync, each feed six hours after its last fetch; Sync now (the drawer's
  and Accounts') fetches every feed; a row's Refresh fetches that one. The host is
  asked only for a newer copy than the last (`If-None-Match`, `If-Modified-Since`, with the ETag and
  Last-Modified it gave), so an unchanged feed usually isn't downloaded; a row's Refresh downloads it
  whatever the host says. An unchanged feed (a 304, or the same SHA-1) changes no event; a changed
  one replaces the calendar's events in one step. A failure
  keeps the events and shows on the row in the warning colour: an answer (404, not a calendar)
  waits until the feed is due again, so a dead link isn't asked at every sync, while a feed not
  reached rests 30 minutes before a sync tries it again (Sync now and Refresh ask at once; up to
  1.4.0 it was tried at every sync). The server's calendars sync first and the feeds after them, so
  a slow or dead feed never holds up an edit's push (up to 1.4.0 the feeds went first). A feed
  removed while it was being fetched leaves nothing behind. The link is never shown whole or logged (a private feed's address
  is its password): the row shows its host and last fetch.
- **Without an account** the subscriptions still sync: the background sync is booked while an
  account or a subscription is set, and signing out removes the server's calendars only.
- **Remove** asks first, then the calendar and its events go.

## Reminders

After every sync, every change, a start of the app, a reboot, an update and a change of time or
zone, the phone works out the next reminders (occurrences of every calendar, shown or hidden, as
One Calendar rings them (up to 1.4.0, hiding a calendar silenced it), from a day ago to
five weeks ahead, the longest reminder an event can carry, four weeks, and a week more; up to 1.2.2
it looked eight days ahead, so another program's two-week reminder rang late; an event's own
VALARMs only: one without any never rings) and sets one exact alarm for the soonest. When it goes off, a sync runs first, so an event moved or deleted elsewhere
doesn't ring, but it is waited for 5 seconds at most and goes on by itself after that (up to
1.1.1, a hung connection could hold the reminder about 75 seconds); that sync leaves the
subscriptions out. Then every reminder due rings, each once (the laptop's rule: one stays
due until its event starts, and of several overdue only the latest rings), and the next alarm is
set. A snooze the phone was off for doesn't ring once its event is over. A notification shows the
title, the time (with its day, unless that is today) and the place; tapping it opens the event, and
its Open and Snooze actions do what they say (phase 2). An event with a meeting link has Join before
them, as the laptop's card does: it opens the link, and the notification stays. The tap opens the event also when the app
was closed, as does an agenda widget's event: the request waits until the calendar collects it,
and is handled once (0.3.1 dropped one made before the calendar's first frame).

**Dismissed on one, gone on both.** The laptop app rings for the server's calendars too, so the two
share what was dismissed: one line a date of an event, its UID, its start now (the day, for an
all-day one) and when it was dismissed, the later one winning, kept three days past both
(`DismissalSync.kt`). A dismissal settles the reminders of its date due by then and none due later,
and ends a snooze set before it, here too; an event moved has another start and rings again.
Swiping a reminder's notification away or opening the event from it dismisses it; Snooze doesn't.
It is sent at once by itself (one property read and written, no calendar), or by the sync booked
for when there is a network. The laptop's come in with every sync, the one before a reminder rings
included, and take down their notification; while one shows, the property alone is read again
about 2, 5 and 15 minutes after it rang. Snoozes, the phone's own calendar and the subscriptions
stay on the phone.

Permissions: `USE_EXACT_ALARM` (Android 13+), `SCHEDULE_EXACT_ALARM` (Android 12),
`POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `INTERNET`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`
(Options' Battery row); `ManifestTest` checks each.

HyperOS turns the app's Autostart off at every install, and then nothing starts the app after a
reboot or a kill: no alarm is set again, no widget redraw, no background sync. Where the phone
says (Xiaomi's app op 10008, read as xrnrule reads it), an ongoing "Autostart off" notification
shows whenever the app starts or comes to the front, its tap opening the switch, until it is back
on.

## Alarms

A reminder is a notification. An event can also have an **alarm**, which rings until it's stopped.
It rings in the owner's clock app, xrnclk (`com.xern.xrntool`, not public), which is built for that;
xrncal only says when. The link is a signature permission, so in a build signed with another key,
or without xrnclk on the phone, none of what follows shows.

- **In the editor**, under Reminder, for a timed event: None, Phone, Watch, or Phone and watch, and
  how long before (at the start, 15 minutes to 4 hours). A new event has none.
- **Kept in the event**, as `X-XRNCAL-ALARM;X-RINGS=PHONE:-PT1H` (`WATCH`, `BOTH`). It isn't a VALARM,
  because every calendar program rings those as reminders, so the laptop would show one more. The
  laptop app keeps it as it keeps any property it doesn't know. A whole series' alarm reaches its
  changed dates that had none of their own, as its title does. An all-day event has none.
- **An event that can't be changed** (a subscription's, a read-only calendar's) has its alarm kept
  on the phone instead; it is set as it's picked, there being no ✓.
- **Sent** after everything that sets the reminders again (a sync, a change, a start, a reboot, a
  change of clock or zone) and each evening: all alarms of the next 14 days, at most 50, in place of
  those sent before. Without any, and none sent before, xrnclk is left asleep.
- **Options, Reminders, Alarm**: what rings (Phone) and when (1 hour before) as a new alarm starts
  out, and "Suggest for the first event of a day" (on).
- **The suggestion**: from 20:00 for tomorrow, and after midnight for today, when the day's first
  timed event begins before noon, has no alarm, and nothing rings that day before it: "09:00 Lecture",
  "Alarm 08:00", with the button "Set 08:00". Once per event; nothing is set without the button. The
  one taken is kept on the phone, not written into the event: it is for that date alone, follows the
  event when it moves, and shows in the editor. Saving that date there puts it into the event;
  saving the whole series leaves it with its date. "Notification data sensitive" hides the title on
  the lock screen here too.

## Settings (phase 1; phase 2 splits them into One Calendar's Options pages, item 11)

- Account: server address, user name, password; Connect; the calendars it found and the last
  sync; Sync now; Sign out (removes the account's calendars from the phone).
- Conflicts and refused changes, each with Keep mine and Keep theirs.
- Week starts on Monday, Sunday or Saturday (the phone's by default).
- Default view: Month, List, Week or Day.
- Default reminder for timed events (10 minutes) and for all-day events (none).
- New event length (15 to 120 minutes, an hour by default).
- Clock: as the phone, 12-hour or 24-hour.
- Week numbers; lunar dates.
- Default calendar for new events.

## Tests

- `domain/`: JVM tests with the laptop app's vectors: lunar dates and anniversaries, holidays,
  all-day ends, reminders, event length, clock minutes, VTIMEZONE (read back every 13 hours over
  the span for 17 zones), bounded recurrence (the same dates as lib-recur's own walk for 37 rules,
  and the cost limits), expansion across summer time, UNTIL in zones, Windows zone names; and the
  iCalendar round trip, edits, repeat rules, the month grid, the list and the time grid.
- `app/`: the sync engine against a real **Radicale 3.9.3** started on a free port with a
  throwaway folder and a made-up user (skipped when it isn't installed; `XRNCAL_RADICALE` names
  its executable): discovery, the first sync, incremental sync, an offline edit sent later, a
  412 conflict, a series with an override, deletes both ways, a home that answers 404 or lists
  nothing, a "This and following" split read back by a second phone. `ManifestTest`. Reminder
  planning. Against stand-in servers: what a calendar list may remove (`CalendarListingTest`),
  changes made while a sync sends (`SyncWhileEditingTest`), a reminder while the server hangs
  (`ReminderRingTest`), reminders dismissed here and on the laptop (`DismissalsTest`). Subscriptions against a stand-in feed server (`SubscriptionsTest`), the
  links and feeds themselves in `domain/` (`FeedsTest`), schema 2 opened by schema 3
  (`DatabaseMigrationTest`), the channels per calendar (`ReminderChannelsTest`), the dot
  (`PendingMarkTest`), the text shared (`ShareTextTest`) and the month picker (`JumpTest`).
- CI (GitHub Actions) installs Radicale 3.9.3 with pip and runs every test and a debug build.
  Robolectric runs offline on the Android jar Gradle resolves (and CI's Gradle cache keeps): its
  own download from Maven Central failed a run now and then.

## Phase 2: close the gap to One Calendar and the laptop

The owner used 0.1.0 beside One Calendar on the same data and beside xrncal on the laptop, and
found it "not really close enough to both". Phase 2 closes those gaps, in the order the owner
meets them. One Calendar's phone app (seen on the owner's phone, its public listing and help
pages) sets the layout; the laptop app sets the extras (wallpapers, second zone, emoji, typed
dates, suggestions, event colours). Its name, logo and artwork stay out.

### Defaults: the owner's laptop and One Calendar

A new install starts as the owner has both set up: dark theme, the "Cyber City" wallpaper with
overlay darkness 0.15 and blur 2; 24-hour clock; week from Monday; week numbers and lunar dates
on; no second time zone (Asia/Ho_Chi_Minh is first in the editor's zone list); time picker in
15-minute steps; opens on Week; day starts at 07:00, as on the laptop; hour size Medium; month day pop-up on; new
events an hour long; reminders 15 minutes (timed) and 12 hours (all-day). An update from 0.1.0
keeps every choice the owner made, except that the two reminder defaults still at 0.1.0's own
values (10 minutes, none) move to One Calendar's (15 minutes, 12 hours): 0.1.0 saved every
setting whenever one changed, so the stored values can't say whether they were chosen. The
theme stays dark on the phone (the laptop follows the system: each device keeps its own). Until
settings version 5 the day started at 08:00 with Ho Chi Minh as the second zone; a phone that had
the app before keeps those unless they were changed, saved or not (`DefaultsMigrationTest`), and
only a new install starts with the laptop's.

### 1. Wallpaper and translucent chrome

A picture behind every view, as on the laptop and in One Calendar's themes: the picture (cropped
to fill, blurred on Android 12 and later), a black overlay at the chosen darkness, then the views
drawn over it with see-through backgrounds: the top bar and the weekday row darker, the grid
lines faint, the chips solid. The laptop's four presets ship with the app (Misty Forest, Purple
Sunset, Cyber City, Cosmic Night: Unsplash photos under the Unsplash License, as the laptop notes
them), plus "No image" (the plain One Calendar themes of phase 1) and **Import from the gallery**
through Android's photo picker, which needs no permission: the picture is scaled down to 1600 px
and kept in the app's own files. Settings, Theme: wallpaper, overlay darkness (0 to 0.8), blur
(0 to 20), app theme (System, Light, Dark; Dark by default) and the signal colour (today's date
and the time line; One Calendar's red by default until xrncal's touches made it the laptop's).

### 2. Colours

- **Calendar colours** are One Calendar's palette, the Google-style colours (Tomato #D50000,
  Flamingo, Tangerine #F4511E, Banana #F6BF26, Sage, Basil #0B8043, Peacock #039BE5, Blueberry
  #3F51B5, Lavender, Grape #8E24AA, Graphite #616161, and Google's calendar colours such as Cocoa
  #795548, Mango #F09300 and Pistachio #7CB342). Options, Calendar colors lists every calendar as
  a bar in its colour with a picker, as One Calendar does.
- **A colour picked for a server calendar is written to the server**: a CalDAV `PROPPATCH` of
  Apple's `calendar-color` (`#RRGGBBFF`, as Apple and DAVx⁵ write it) on the collection, sent at
  the start of the next sync. Until it goes through the calendar keeps the new colour here and is
  marked; the server's colour then wins again at every sync, so the laptop (which reads the same
  property) and the phone agree. A server that refuses it leaves the colour here and the reason on
  the calendar. The phone's own calendar and the holiday calendars change here only.
- **Per-event colour** (One Calendar and the laptop both have it): the colour square beside the
  editor's calendar row; "Calendar colour" or one of the palette. Written as RFC 7986 `COLOR`
  with a lower-case `#rrggbb`, as the laptop writes it; read back from any hex value (a CSS name
  another program wrote is kept and ignored).

### Reminders (owner's decision: like One Calendar)

- **An event with no VALARM of its own never rings.** Phase 1's "no VALARM means the default"
  is gone, on the phone and (by the owner's same decision) on the laptop.
- The defaults (timed 15 minutes, all-day 12 hours, in Options, Reminders) only fill in a **new**
  event's reminder, which is then saved as a real VALARM the laptop sees.
- An event whose reminders are all removed is written with no VALARM. The `ACTION:NONE` marker
  of phase 1 no longer means anything to either app and is no longer written; it is still read as
  "none", and a save that leaves an event with no reminders drops it.
- After the update the alarm 0.1.0 set for an event with no VALARM is cancelled: the update
  broadcast, the app's start and every sync work the alarm out again under the new rule.
- The editor offers One Calendar's list: None, at the start, 5, 10, 15, 30 and 45 minutes, 1, 2,
  3, 4, 6, 12 and 18 hours, 1 and 2 days, 1 week; and, past its list, 3 days and
  2 weeks. Several reminders stay allowed, as on the laptop
  ("+" adds one).

### 3. Month view like One Calendar's

- Each cell holds as many chips as fit its height (five on the owner's phone), and **"+N" beside
  the day number** counts the ones left out ("26+1"). No line is kept back for it any more.
- A chip is **two lines of small text tall**, as One Calendar's: a long title wraps onto its
  second line instead of being cut to a few letters ("Quarterly / review" rather than 0.2.0's
  "Quarterl"). The day number is smaller (13 sp, a 16 dp row) to leave room for five.
- The lunar day stays at the right of the number (xrncal's own); today's number is in the signal
  colour and its cell tinted (white on a circle of it since xrncal's touches, below).
- A chip shows the title only, as One Calendar's month does. Options, Views can lead timed chips
  with their start time, as the laptop's wider month does ("10:30 Dentist"); off by default,
  because on a phone the time left 3 or 4 letters of the title.
- Tapping a day opens One Calendar's **day pop-up** (item 7) when "Month day pop-up" is on (the
  default), else that day's Day view.

### 4. Week and day views like One Calendar's and the laptop's

- **The day starts at 07:00** (the laptop's; 08:00 on a phone that had the app before settings
  version 5): the grid opens scrolled to the "Start time of day" (Options,
  Views), placed again while the layout settles until the owner scrolls. Below midnight the grid
  keeps a blank as tall as needed for the day's start to reach the top, as One Calendar does: in
  0.2.0 and 0.2.1 the day's start to midnight was shorter than the screen, the grid could not
  scroll that far, and it opened with midnight at the bottom and about 05:00 at the top.
- **Hour size** Small (30 dp), Medium (45 dp, the default: One Calendar's hour on the owner's
  phone, so 08:00 to midnight about fills the screen as it does there) or Large (56 dp). Pinch zoom of the grid is left out:
  it fights the pager's swipe, and the setting does the job.
- **The gutter writes the hour as a number only** (the owner's choice): `08`, `09` … `23`, or
  One Calendar's `8a` on the 12-hour clock.
- **The second time zone** (laptop): under each hour in the gutter, that hour in the second zone,
  smaller, when it differs from the phone's, written the same way (`04`); a zone off the whole
  hour keeps its minutes (`02:30`).
- Event blocks: the title, then the time range (when the block has room).
- Week header: One Calendar's "Mo 23" with the lunar day under it; today's in the signal colour
  (the laptop's stacked header since xrncal's touches, below).
- **Moving by dragging** (round 8, Google Calendar's way and the laptop's; One Calendar's help
  doesn't describe it): a long press on an event lifts it with a haptic tick, a ghost follows the
  finger with the new start, and the release drops it. A timed event keeps its length and its own
  time zone, its start snaps to the quarter hour under the place it was held, and the hours scroll
  when the finger nears their top or bottom edge; in the week it moves across days too. An
  all-day bar in the week's strip moves by whole days. The drop is saved as the editor saves (pushed
  to the server with the next sync). As the laptop's drop (2026-12-15): a repeating event's drop
  changes that date alone, without asking, a changed date of the series; and a timed event let go
  at another time (in the hours, or on another day of the month) asks Move here or Copy here over
  its title and new time (repeating: Move here, Copy this occurrence only, Copy the whole series;
  dismissed, nothing changes). A copy is a new event in the same calendar that shares only the
  title (no repeat, place, notes, colour or own reminders) and stays on the day it starts on, its
  end at the last quarter hour before midnight at the latest; the whole series' copy keeps
  everything and repeats from where it was dropped, under a UID of its own. "Moved", "Changed" or
  "Copied" with Undo shows for a few seconds. Holidays and read-only calendars (subscriptions,
  shared read-only) don't lift.
  - **The end** (round 9): held by its foot (the last third of the block, 16 dp at most), an event
    keeps its start and its end follows the finger by the quarter hour, from a quarter hour after
    the start to midnight; the block shows both times, its length as the laptop's resize label
    ("1h 30m") and a grip. One over midnight has its edge on the day it ends. Sideways the finger
    changes nothing (the laptop's rule: an edge that stretched an event over days made 25-hour
    ones by mistake). The Undo says "Changed".
  - **The start** (2026-12-15, the laptop's top edge): held by its head, the same part at the top
    on the day it starts, its end stays and its start follows the finger, from midnight to a
    quarter hour before the end.
  - **New events over the hours** (2026-12-15, the laptop's drag over empty hours): a long press on
    an empty quarter hour, dragged up or down, picks the hours between, shown with their times,
    and letting go opens a new event over them; let go where it was held, it is the tap's new event
    at that hour.
  - **Between the all-day strip and the hours** (round 9), in the day view too. An all-day event
    dropped on the hours starts at the quarter hour it is dropped on and is as long as a new event
    (Options' default appointment length), however many days it had. A timed one dropped above the
    hours, on the strip or the days' names, takes that day, and as many days as it covered when it
    is a day or longer; a night is one day. A week with no all-day events shows a line of the strip
    over the first hour meanwhile. Its reminders change with it, as each kind counts from its own
    start (15 minutes before would ring at 23:45, 12 hours before an all-day day at 02:00 for a
    14:00 event): they become the new kind's default, and one two or more days ahead stays as many
    days ahead. An event without a reminder stays without.
  - **In the month** (round 9): an event dragged to another day on screen keeps its time, or its
    days when it has several; the day under the finger is outlined.
  - Left out: changing the day in the day view (it has one column), dragging on to another week
    or month, and an event behind a month's "+N".

### 5. Top bar like One Calendar's

- Title and subtitle: Month "November"; Week "November" over "week 48"; Day "Tuesday 24" over
  "November"; List "November"; Year "2026" (the year is added to a month that isn't this year's).
  **Tapping the subtitle zooms out** to the month. **Tapping the title, or holding Today, jumps
  to a date**: a month picker, the year between ‹ and › over the twelve months, the month on
  screen filled and this month in the signal colour, as One Calendar's Windows app has one;
  picking a month opens the view on its first day (today, for this month), 99 years either way.
- **A dot beside the title** while changes to the server's calendars wait to be sent (the
  accent), or when the last sync failed, a calendar couldn't be synced, or a change was refused or
  is in conflict (the warning colour). The phone's own calendar never counts.
- Buttons: **+** (a menu with "Add appointment"), **Filter** (a pop-up of every calendar with a
  checkbox in its colour, grouped by account, the holiday calendars last, as One Calendar's
  filter), and **Today** (today's date in a calendar glyph).
- The drawer follows One Calendar's: List, Month, Week, Day, **Year**; Search; Sync; Accounts,
  Options. The calendar switches of phase 1 move to the filter.

### 6. Year view

Twelve mini months, three across (One Calendar and the laptop). Each day with events is tinted
in the colour of the calendar with the most events that day (a tie goes to the one whose event
comes first), with the lunar day small under the date; today in the signal colour. Tapping a day
opens its Day view. Swipe between years.

### 7. Day pop-up

As One Calendar's: the day as a red title ("TUESDAY 24", the lunar date beside it), **Add
appointment**, **Day view**, then the day's events as cards in their colours with their times.
Tapping an event opens it.

### 8. Tapping an event opens the editor straight away

As in One Calendar and on the laptop; the detail page of phase 1 is gone.

- The editor's bar: ✕, **Delete**, ⋮ (**Copy**: a new event with the same fields; **Share as text**:
  the title, the date and time, and the place, a line each, for a chat app, which shows an `.ics`
  file as an attachment nobody opens; **Share as .ics**: the event as an `.ics` file), both
  through Android's share sheet; **Save as template**, ✓.
- **Delete** closes the editor and shows "Deleted" with **Undo** for a few seconds, as the laptop
  does; Undo puts the event back as it was (made again on the server if the delete had already
  gone there).
- A date of a repeating event opens with that date's fields; **"This event", "This and following
  events" or "All events" is asked on ✓ or Delete**, when there is something to save, not before
  the editor opens. "This and following events" splits the series as the laptop does: the series
  ends the moment before that date (UNTIL), and a new event (its own UID and resource) starts
  there with the editor's fields, repeating as the old one did from there (to the same end, or for
  the dates its COUNT had left, its named days moved with a moved start) unless the editor gave it
  a rule of its own; the deleted and changed dates after the split go with it. A delete ends the
  series before that date. From the series' first date both are the whole series. "All events"
  moves the series as far as that date moved, as the laptop does: the days its rule names go with
  it (a weekly Tuesday moved to a Wednesday is Wednesdays) unless the editor named others, its
  UNTIL as much unless the editor picked an end, and its deleted and changed dates as far as its
  dates go (not at all for "every weekday" started a day later). Up to 1.2.2 the rule kept its
  days and its UNTIL, so such a move left the series on Tuesdays and lost last dates. A changed
  date whose title, place, notes or colour were the series' takes the series' new ones; one with
  its own keeps it (up to 1.2.2 a renamed series left its moved dates under the old name).
- Events that can't be changed (a read-only calendar, a holiday) open the same editor with its
  fields locked and no ✓ or Delete; only an alarm can be set on one ("Alarms"). An event that couldn't be sent shows why at the top, with
  Keep mine and Keep theirs.
- The lunar date shows under the start date.

### 9. Editor, with the laptop's extras

One Calendar's fields, but since 1.11.0 not its form of labels over boxes: a grey page (in the dark
theme, the dark page) with the title in large letters beside a bar of the event's colour, and cards
of rows, each its name at the left and what it is set to at the right, on one line. The page covers
the wallpaper, and its bar has no colour of its own. In this order:

1. **Title**, with an **emoji button** beside it: the laptop's panel, the emojis picked most
   first, then its built-in set by kind; the pick replaces the emoji the title starts with.
   **Title suggestions** from the events already there (the laptop's ranking) show under the
   title as it is typed, after the templates it starts. **Templates**: the **Template** row of a new
   event, always there, lists those kept, each in its colour with its length. A tap fills the
   fields at the start already chosen, or at the template's own time when none was (opened from +, not from an hour) (the calendar too, if it can still take events; a template
   with no reminder list keeps the new event's defaults, as Copy does), the bin deletes one, and
   "Save this one" keeps the event being written, as ⋮ → Save as template does for any event. A
   template is a title, calendar, all-day, start time, length (minutes, or days for an all-day one), place,
   colour and reminders (not the date, repeat or description; one per title,
   newest first, thirty at most, in the `templates` preferences as tab-separated lines under a
   version line). Since 1.12.0 the laptop has the same list ("Sync", 2).
2. **Natural-language entry** for a new event (the laptop's `natural-entry.ts`, ported with its
   test vectors): a date, time, length or repeat typed into the title ("Lunch with Sam tomorrow at
   12:30", "Họp 3h chiều thứ 6") fills those fields, and "Saved as …" shows the shorter title it
   will save.
3. **All day**; **Starts** and **Ends**, whose date and time are each tapped (the time list is in
   the 15-minute steps of Options), the lunar date under the start; **Time zone**, quieter while it
   is the calendar's own (its list leads with the preferred zones and the phone's).
4. **Calendar**, with the **event colour** at the end of its row.
5. **Repeat**: never, every day, week, month or year, or Custom, which opens One Calendar's
   compact form under the row: "every [N] [days / weeks / months / years]", "on [M T
   W T F S S]" for weeks (monthly, as Google Calendar offers it: "day 25", "the fourth Friday"
   while every month has one, and "the last Friday" when the start is in the month's last seven
   days, so a fourth Friday that is also the last offers both, `BYDAY=4FR` or `BYDAY=-1FR`; a
   fifth weekday offers the last alone; a "last" rule read stays the last when the form changes
   something else, where up to 1.2.2 a start on the fourth Friday wrote it back as the fourth;
   a start moved to another week of the month takes that week's place, as the laptop's form does:
   "the last Friday" moved to the second Friday becomes "the second Friday", and a rule read as
   "the last" under a start outside the last week opens as Custom),
   "ends [never / on date / after N times]". A rule this form can't show is kept as it is
   ("Custom").
6. **Reminder**, One Calendar's list (above) to tick, several allowed; then the **Alarm** ("Alarms").
7. **Location**, with **suggestions from places used before** (the laptop's ranking).
   Under it the **meeting link**, only when the event has one: a tap opens it, in a read-only event
   too. It is the URL property, http or https alone (anything else shows as nothing), set on the
   laptop; saving here leaves it as it was. A changed date without one has its series'.
8. **Description**. Under it a row for each address in it, a tap opening it, in a read-only event too:
   the first three, then "+N" for the rest; the meeting link isn't repeated. The description may be
   a stranger's (an invitation), so only `http`, `https`, `mailto` (the address alone) and `tel`
   (the dialler, which calls nobody by itself) count, and a row says what opens: the host whole and in its ASCII form,
   so a lookalike letter shows, and nothing for one with a name before an `@`. `TextLinks.kt` and the
   laptop's `text-links.ts` hold the same samples.

### 10. Search

One Calendar's **Future** and **Past** tabs: Future lists each matching event at its next date,
soonest first, however far ahead (up to 1.2.2 it looked two years ahead, so an event planned
further off was in neither tab); Past at its last date before now, latest first, as far back as
Options' history. A date in another year than this one has its year.

### 11. Options

One Calendar's Options list, each a page:

- **Views**: first day of week, time format, week numbers, startup view, month day pop-up, start
  time of day, hour size, lunar dates, second time zone, times in month chips.
- **Appointments**: default calendar, default length, suggestions (titles and places).
- **Calendar colors**: every calendar's colour (item 2).
- **Theme**: item 1.
- **Reminders**: the defaults for timed and all-day events; notifications: hide details on the
  lock screen, the snooze length, and Android's notification settings for the app, where each
  calendar has a channel of its own (item 13).
- **Synchronisation**: history (how far back events are shown and searched: 1, 2, 3, 5 years or
  all, the default, as the laptop shows every year, where One Calendar keeps three; the phone
  keeps every event's text either way, so the sync needs no new rules), and the automatic
  interval (15 minutes to 6 hours; 30 minutes by default, as in phase 1). Under them **Autostart** (On or Off, where the phone says) and
  **Battery** (Unrestricted or Optimised, xrnimg's row), each opening its switch.
- **Time zone**: use the phone's (the default), or a chosen zone the app shows everything in.
- **Widget options**: item 12.
- **Emoji options**: on or off, and the favourites (the most used, as the laptop counts them;
  cleared here).
- **About** (xrncal's own, after One Calendar's list): the xrn tile, then the version and the app
  id ("Other apps", item 5).

**Accounts** (the drawer, as One Calendar's Accounts): the CalDAV account (address, user,
password, Connect, Sync now, Sign out, which asks first and counts the changes not yet sent that
it would throw away), the last sync, and the events that couldn't be sent, each
with Keep mine and Keep theirs.

### 12. Home-screen widgets

The owner keeps One Calendar's Agenda widget on the home screen. RemoteViews, as the other xrn
apps' widgets (no Glance: one less library, and the list uses Android 12's
`RemoteCollectionItems`, so no service is needed):

- **Agenda** (redesigned 2026-11-26, the owner's pick of four designs: "day chips"; the "next up"
  card over it was taken out the same day, so the next event stays on its day with the rest):
  - The **days** that have events within the next 7, 14 (the default, One Calendar's) or 30
    days, as Widget options set, scrolling, 14 dp apart: a 40 dp column with
    the short weekday in capitals (red for today and the weekend), the date in a 26 dp circle
    (filled red, the date in white, for today) and the lunar date under it when Lunar is on
    (mùng 1 as a teal chip with a ring, `1/11`, Tết as `Tết`; rằm as a gold chip with a dot, `15`;
    any other day plain, `18/10`). Beside it the day's events as **chips**, 7 dp apart, tinted
    with their calendar's colour (22 % in the dark theme, 14 % in the light), each with a dot of
    it, the title, and `09:00 – 09:30 · Room 4`, `All day`, the one time when an event ends as it
    starts (`23:59`); over midnight, the start and the weekday it ends (`22:00 – Fri 02:00`) on
    its first day, `until 02:00` on its last and `All day` between. All-day events first, as
    before; a timed event over is left out.
  - A day left with nothing disappears, as empty days do. With nothing at all coming,
    "No events". At most 80 rows (each day and each event one) over 7 or 14 days, 171 over 30
    (a month of three events a day is about 85 KB of RemoteViews, far under the binder's 1 MB).
  - A tap anywhere opens the Week view (the owner's choice, 2026-12-15): on a day (its date, a
    chip, or the row around them) the week holding it, anywhere else this week. Except the "+" in
    the bottom corner, always there: a new event, as the icon's (12a). It is a quiet circle of the
    widget's ground and text colours, and the last day ends above it.
  - Kept right without waking the phone: the agenda books its next redraw for when the next timed
    event on it ends and leaves the list, nothing when none will. The alarms are non-wakeup
    `AlarmManager.set(RTC)` alarms, so no exact-alarm permission; Android may deliver those as
    late as 3/4 of their wait (an hour at most), so each is set at 4/7 of its wait, or an hour
    before on a long one, and set again, with nothing drawn, when it comes early. Midnight's
    redraw of every widget goes the same way.
  - The colours: Widget options' background, opacity, text and the today colour; the rest follow
    the widget theme (muted text at 70 % of the text colour, the moons' teal and gold). Corners of
    22 dp.
- **Month**: this month as a grid with each day's events as coloured bars, drawn as a picture of
  the widget's size; tapping opens the Week view on this week.
- **Date icon**: today's weekday and date in a calendar glyph; tapping opens the Week view on this week.
- Widget options: theme (dark or light), text colour, background colour and opacity, the
  agenda's days ahead (7, 14 or 30), and which calendars show. Widgets are drawn again after every sync and change, and at midnight; the
  agenda also when an event on it ends.

### 12a. The app's icon, held down

**New event**, **Search** and **Today** (`res/xml/shortcuts.xml`, the launcher's own menu). New event
opens the editor as the top bar's "+" does, on today, in the default calendar, once the calendars are
read; a new event being written, or an event with unsaved changes, stays open instead. Search and
Today ask "Discard changes?" first when there are any. The shortcuts go through `ShortcutActivity`,
in a task of its own, since Android clears the task a shortcut starts. Today shows today in the view there is. A widget's
taps and these are held until the calendar's first frame, so one that starts the app isn't lost.

### 13. Notifications

A reminder's notification has **Join** (only with a meeting link), **Open** and **Snooze** (5, 10, 15, 30 minutes or an hour, as the
laptop offers; the length is chosen in Options, Reminders, 10 minutes by default). Before a timed event
has started there is **Until it starts** too, which rings it again at its start (once, with a
reminder at the start as well). Android shows three actions, so with Join there Open is left
out: a tap on the notification opens the event. A snoozed
reminder rings again at its new time, even after a reboot.

Each calendar that can ring (the server's, the phone's own, a subscription) has a notification
channel of its own, named after it, in a group "Reminders", so Android's settings (HyperOS's too)
can make one calendar ring through and keep another silent, with no setting in the app. The
channels are kept to the calendars at every start, sync and sign-out: renamed with their calendar,
removed with it. Up to 1.2.4 every reminder rang on one channel, "Reminders"; on the first start
after the update each calendar's channel takes its importance, sound, vibration, lights,
lock-screen visibility and badge, so the phone rings as it did, and then it is removed.

### 14. Accessibility

Every icon button has a content description ("Menu", "Add", "Filter", "Today", "Delete", …), so
TalkBack names it and tests can find it.

### Left out (and why)

- One Calendar's Tasks (needs a separate app), Invites, the birthday emoji and Security options.
- Guests and the PEOPLE tab: later.
- Lunar-yearly repeats typed into a title ("Giỗ ông 12/8 âm lịch"): the date is filled in, the
  yearly lunar repeat is not (the phone has no lunar repeat yet; the laptop writes each year's
  date).

### Tests added in phase 2

- Unit: the month cell's chips and "+N"; the reminder rule (no VALARM, no ring; defaults only on
  new events; the alarm 0.1.0 set for one is cancelled; snoozing); the settings migration; repeat
  form round trips to RRULE; natural-language parsing and the suggestion rankings with the
  laptop's vectors; the year view's tint; the widgets' data (the agenda's days and chips,
  when it is drawn again, and when its alarms are set); the colour palette.
- Radicale: a calendar colour set by PROPPATCH read back by a second device; a per-event `COLOR`
  round trip; a new event's default reminder reaching the server as a VALARM.
- Previews of every new screen from made-up calendars, rendered to PNGs.
- `AgendaWidgetTest` (Robolectric): the agenda widget's RemoteViews applied by the framework's own
  code in a widget host, dark and light, with made-up events: the days and their chips, all-day
  days, nothing at all, the taps on a chip and a date, and an early alarm set again.
  Each case is saved as a picture (`-Pshots=<dir>`, or `app/build/shots`).
- `ManifestTest`: the widgets' receivers and the share provider (Snooze is an explicit broadcast to the reminder receiver, which needs no filter).

## Motion

Since 1.11.0. Compose times all of it, so Android's "Animator duration scale" stretches it or, at
zero, switches it off.

- **Pages** (`ui/Motion.kt`): the editor rises into place, Search, Accounts and Options come from the
  side, and each leaves the way it came. A back swipe moves the page with the finger where Android
  tells apps of it, and lets it fall back if the swipe is given up. A page on its way out takes no
  taps, and a page covered by another keeps its state (what was searched for).
- **The views** turn past a third of the way, or on a flick. Changing the view, or going to a
  date, fades the new one in over the old.
- **Events** already read are in a page's first frame (`EventRepository.ready` keeps the last 16
  ranges, until a change), where they came in one frame after it.

## xrncal's touches: the laptop's look over One Calendar's layout

One Calendar's layout stays (top bar, drawer, month cells, list, editor); these carry the laptop
xrncal's signature touches over it.

- **Colours.** The accent is the laptop's: #2383e2 in the light theme, the blurple #5865f2 in the
  dark, in place of One Calendar's light blue. It colours the Options bars, the editor's ✓, switches, the selected drawer item, the `+` menu, links and buttons. The default signal colour (today) is the
  laptop's red, #eb5757 light and #f0616d dark. Settings saved before (version 2 or older) with One
  Calendar's red (#f44336), the old default, move to the new one, since every save wrote it
  whether or not it was picked; any other colour stays, and so does One Calendar's red picked
  after the update.
- **Moon markers.** Mùng 1 (the new moon) and rằm (the full moon), the lunar days people keep,
  are marked as the laptop's LunarLabel marks them, in place of the plain lunar date: a small chip
  tinted in the moon's colour (15% of it for the ground) holding a ring ○ for the new moon or a
  dot ● for the full moon, and the date with its month ("1/10", "15/10", "15/7*" in a leap month).
  The shapes differ, so the colour is not the only sign. The colours are the laptop's, never
  today's red: teal #4fd1c1 and gold #f2c14e in the dark theme, #0b7166 and #8a5a00 in the light.
  Tết is marked as a mùng 1, with the laptop's "Tết" for its text. The week header's lunar line,
  the day header (the chip, then the year's name), the month cell (the glyph and the coloured
  date without the chip's ground, which a seventh of a phone can't hold; a "+N" beside the number
  gives way to it) and the list's day headers carry them. Other days keep the plain lunar date.
- **The laptop's week header**, in place of One Calendar's "Mo 23" on one line: the weekday in
  small capitals on top ("MO"), the date big under it, the lunar date (or the moon's chip) small
  under that. Today's weekday is in the today colour and its date white on a filled circle of it;
  Saturday's and Sunday's names are in the today colour a little faded, as the laptop's. The day
  view's header is the same stack in the gutter's width, with the lunar date and the week level
  with the date beside it. The header is taller than One Calendar's line; the grid's room below
  midnight still lets it open at the day's start.
- **Today on a filled circle** everywhere a date is drawn in a grid, as the laptop draws it: the
  week and day headers, the month cell's number (a circle a little taller than the 16 dp number
  row, so the cell keeps its five lines of chips) and the year's today, tinted day or not.
- **Weekend names in the today colour**: Saturday and Sunday in the month's weekday row, as in the
  week header.

## Other apps

One Calendar answers what other apps ask of a calendar on the phone; xrncal takes that over, so
that once One Calendar is gone, "Add to calendar" in Gmail, a browser or Messages comes here and
not to another calendar app.

1. **"Add to calendar"**: Android's insert intent for `CalendarContract.Events` (`INSERT`, and the
   older `EDIT`, for `vnd.android.cursor.dir/event` and `vnd.android.cursor.item/event`) opens the
   editor on a new event in the default calendar, filled in from the request's extras: title,
   description, location, begin and end, all-day, repeat rule (one lib-recur can't read is left
   out), time zone (the event's own when the zone database knows it, else the app's) and guests
   (`Intent.EXTRA_EMAIL`, a string or a list), which go into the notes as a "Guests:" line since
   the editor has no guests field. Missing times are a new event's: the next whole hour, as long
   as Options say; an all-day event covers the days its times fall on, whether the app sent
   midnight UTC (Android's own way) or the phone's midnight. The new event's reminder is the
   default for its kind. Nothing is saved until ✓. It is an activity of its own, not the
   calendar's singleTask one, so it opens in the asking app's task and ✓ or ✕ goes back there.
   The request gave the times, so a title typed over isn't read for a date. An `EDIT` of an event
   in Android's own calendar store (which xrncal doesn't use) opens a new event with whatever the
   request carries.

2. **.ics files** (a tap in Files, a mail's attachment, a download): `VIEW` for `text/calendar`,
   `text/x-vcalendar` and `application/ics`, from `content:` addresses only (no app can hand
   another a `file:` one since Android 7, and taking one let any app have xrncal open a path in its
   own storage; refused in code too, for an intent naming the editor itself), and a name
   ending in `.ics` for one sent untyped or as `application/octet-stream`. The file is read
   through the content resolver with the read the sending app grants, so no storage permission
   is asked; it is parsed by `domain/ical` (to ICalParser's 8 MB).
   - **One VEVENT** opens the editor as in item 1, with the event's fields: times in its own zone
     when the zone database knows it, else (UTC, floating, a zone only the file's VTIMEZONE
     explains) the same moment in the app's zone; its repeat rule; its reminders, or the
     defaults when it has none; its attendees as the "Guests:" line.
   - **Several** open the import: how many events (a UID's VEVENTs, a series and its changed
     dates, are one), the dates they span, the calendar to import into (the default first), and
     Import. Each event becomes a resource of its own in that calendar, written as the file has
     it (its VEVENTs and the VTIMEZONEs they name; no METHOD), and is sent at the next sync. An
     event whose UID the calendar holds is there already and skipped, so opening the same file
     twice adds nothing; one whose UID another calendar on the phone holds is saved under a UID
     made from the calendar and its own (the same at every import), so no two calendars share a
     UID; one without a UID gets a new one. Then the counts: Added, Already there.
   - A file that won't parse, or holds no event, says so in one line ("Not a calendar file", "No
     events", "Can't open this file").
3. **Time links**: `VIEW` of `content://com.android.calendar/time/<millis>`, which clock widgets
   and other apps send to "open the calendar at this time" (typed `time/epoch` by Android's
   calendar provider, or untyped), opens the calendar (its singleTask activity) on the Day view of
   the date that moment falls on in the app's zone, over whatever was open. The day is kept until
   the calendar shows it, so a link that starts the app is not lost. xrnhub's search adds an
   event's iCalendar UID as the extra `uid`: that event opens over its day, at the date starting at
   that moment, else the one on that day, else the nearest; Back leads to the day. A UID no
   calendar here has leaves the day alone, and the link changes nothing.
4. **Places in a maps app**, as One Calendar's "Navigation": when Location isn't empty, a map
   button beside it in the editor (also on a locked event), and one on each day pop-up card with
   a place, send `ACTION_VIEW` of `geo:0,0?q=<place>` (the place on one line, percent-encoded as
   UTF-8) to the system: the owner's default maps app, or Android's chooser. No app is named and
   there is no setting; with no maps app, "No maps app".
5. **About**, the last Options entry: the xrn tile in place of the app's name, then the version as
   "0.3.1 (6)" (BuildConfig's name and code) and the app id, figures only, so the owner can tell
   which build the phone has.

Tests: the extras (a map in) to a draft (`InsertRequestTest`); an .ics with one event to a draft,
with several to an import plan, skipping a UID already there (`IcsFilesTest`); the time link to
a date (`TimeLinkTest`), its event over the day (`TimeLinkEventTest`); the place to a `geo:` address (`PlacesTest`), in `domain/`; the
extras' names against Android's own and an import into the store (`OtherAppsTest`);
`ManifestTest` for the filters and that no storage permission is asked; About's lines
(`AboutTest`); previews of the import and of About.

## Later

Calendar names, and making calendars on the server; a whole calendar exported as .ics (one event
is shared as one); Google and Microsoft accounts; guests; opening a `webcal://` link tapped in
another app straight into a subscription.
