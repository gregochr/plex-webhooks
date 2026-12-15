package gregochr.homecontrol;

/**
 * What hue-service answered to a command, reduced to what CineLight acts on.
 *
 * @param ok      true when the service accepted the command: a 2xx answer (a {@code Prefer: wait} that ran out is a
 *                plain 202, which counts: the command is queued and CineLight has nothing better to do than carry on)
 * @param status  the HTTP status, or 0 when the service could not be reached
 * @param problem the last segment of the problem type ({@code conflict}, {@code device-offline}), or null
 * @param reason  the problem's {@code reason} member ({@code no-snapshot}), or null
 */
public record HueResult(boolean ok, int status, String problem, String reason) {

    /** The service accepted the command. */
    public static HueResult success(int status) {
        return new HueResult(true, status, null, null);
    }

    /** The service refused the command, or it failed. */
    public static HueResult failure(int status, String problem, String reason) {
        return new HueResult(false, status, problem, reason);
    }

    /** The service could not be reached at all. */
    public static HueResult unreachable() {
        return new HueResult(false, 0, null, null);
    }

    /** True when a restore found no snapshot: the caller falls back to a scene. */
    public boolean isNoSnapshot() {
        return "conflict".equals(problem) && "no-snapshot".equals(reason);
    }
}
