### Changed — compact object headers

The CineLight JVM now starts with `-XX:+UseCompactObjectHeaders` (JEP 519, a product option in JDK 25), which shrinks every
object's header and so the heap. The tests and PIT run with the same flag, and the Docker build test checks the image carries it.
