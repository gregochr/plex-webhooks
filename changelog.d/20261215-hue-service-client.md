### Changed — Lights now go through home-control's hue-service

CineLight no longer talks to the Hue bridge itself: `hue-java-client`, the bridge address, id and application key are
gone from its settings, and every lighting call is a request to hue-service (`hue.service-url`, `hue.group`, and scene
keys picked from its catalogue). Re-enter the start and stop scenes as hue-service scene keys (`lounge_relax`, not a
bridge UUID).

### Added — Lights follow the whole film, from CineFilm's Plex-format webhooks

The first play of a film snapshots the room and recalls the start scene; pause recalls the stop scene and resume the
start scene; at the credits (`media.scrobble`) the room fades back to its snapshot over what is left of the film (the
stop scene when there is no snapshot); stopping during the credits leaves the fade alone. A playback that carries
`skipLights: true` ("Dim the lights" off) touches nothing. Turn the movie scrobble rule on (it is the credits event).

### Changed — Set up: two things to do on an existing install

Delete the old `hue.hub-address`, `hue.hub-id` and `hue.application-key` lines from `application.properties` (they are
no longer read), and turn the movie scrobble rule on (`plex.movie-scrobble-enabled=true`): the credits event fades the
room back to how it was, and CineLight now warns at start-up when Hue is on and the rule is off.

### Changed — Events run in order, and the webhook answers at once

Plex events are applied one at a time on a single queue in the order they arrived (64 deep; a full queue records the
event as failed with a warning), so a pause and a resume can no longer swap. A stop that is switched off or never
arrives no longer leaves a film's session open: a rewatch is dimmed. A command that hue-service answers `stale` or
`queue-full` is retried once. The Debug endpoint only recalls scenes and no longer touches a real playback's session.
Logs no longer carry the Plex payload or titles. The `skipLights` flag name awaits CineFilm's decision.

### Fixed — Review follow-ups: sessions, the debug wait, and more logs without personal data

A stop of another item no longer ends a film's session or cuts its fade; the session now ends at the film's own end
time (plus five seconds), so a pause or a no-snapshot credits can no longer make a play of the same film look like a
rewatch. The Debug endpoint stops waiting after 60 s (504) and is released if the queue shuts down or an event fails.
The dashboard's SSE client address and browser, and the DIRIGERA hub's address, are no longer logged.
