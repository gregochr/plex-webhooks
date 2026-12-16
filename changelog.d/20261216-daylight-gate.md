### Added — The lights can leave a play or resume alone in daylight (off by default)

Set `daylight.enabled=true`, `daylight.latitude` and `daylight.longitude` (and optionally `daylight.offset-minutes` and `daylight.zone`) and a `media.play` or `media.resume` while the sun is up is ignored and shown as "Ignored · daylight". A pause, the credits, a stop and the Debug page are never gated. Invalid values turn the gate off with a warning; if the sun's times cannot be worked out (polar day or night) the lights act as before. Sunrise and sunset come from solar-utils, offline.

### Removed — The unused postcode and sunrise-sunset lookups

The postcodes.io and sunrise-sunset.org clients have had no caller since February; they, the `postcode` setting, `RestClientConfig`, their live `real-api` tests and the weekly `real-api-smoke.yml` workflow are gone. Delete `postcode` from your `application.properties` if you like: nothing reads it.
