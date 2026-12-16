### Added — Edit the daylight gate on the dashboard

The Config screen has a "Daylight" section: a switch, latitude, longitude, an offset in minutes and a time zone, saved with `PUT /api/config/daylight` (same sign-in as the other config writes). It checks the values with the same rules the gate reads them with, and shows what the gate is doing now (on, off, or off because of a named problem), today's sunrise and sunset, the window that counts as light, and whether it is light now. `GET /api/config` and the `config` event gain a `daylight` block. Editing `application.properties` by hand still works.

Whether the gate is on or off, a value is saved only if it is made of the characters its setting needs (a decimal number, whole minutes, a zone id of letters, digits and `/ _ + -` up to 64 long), so nothing the properties syntax reads as more than the value can be written. Off also saves blank or out-of-range values; on needs them in range.

The Daylight section re-reads the gate's report every minute and when the tab is shown again, so "Daylight now" and the sun times stay right on a dashboard left open across sunrise, sunset or midnight. Only the report is refreshed: a draft being edited is kept, and nothing is fetched or applied while a save is in flight.

Config changes are now ordered end to end: the change, the snapshot of it and the queuing of its `config` event happen under one lock, and one dispatcher thread sends the events, so dashboards receive them in the order the changes were made (and a slow dashboard no longer holds up the request that made a change).

Every configuration the server hands out (`GET /api/config`, a save's answer, each `config` event) now carries a `revision` (`bootId` and `seq`), numbered under the same lock as the change. The dashboard applies a configuration only if it is newer than the one shown (another `bootId` means the server restarted), so an older event can no longer replace a newer save answer, whatever order they arrive in.
