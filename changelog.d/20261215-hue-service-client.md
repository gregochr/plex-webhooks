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
