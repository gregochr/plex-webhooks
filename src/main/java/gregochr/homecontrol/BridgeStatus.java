package gregochr.homecontrol;

/**
 * The {@code bridge/home} resource of hue-service's {@code GET /v1/state}, as the dashboard shows it.
 *
 * @param online      true when commands can work
 * @param id          the bridge's hashed id, or null before the first full read
 * @param keyRejected true when the bridge refused the service's app key
 */
public record BridgeStatus(boolean online, String id, boolean keyRejected) {
}
