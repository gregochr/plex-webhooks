/** The server keeps the last 100 media events; so do we. */
export const HISTORY_LIMIT = 100;

export const initialState = {
  nowPlaying: null,
  history: [],
  scenes: null,
  config: null,
  // The optimistic config of the latest write that has not been confirmed, refused or superseded; a rollback is
  // allowed only for it. A token held apart from `config`, so a report-only refresh cannot make a rollback fail.
  pendingWrite: null,
  // The server's revision ({ bootId, seq }) of the config on screen, and of its daylight block, which a refresh
  // can bring on its own. Every config the server hands out carries one; one is applied only if it is newer than
  // what is shown (see `isNewer`), whichever channel it came by and in whatever order, so an older answer can
  // never replace a newer one.
  revision: null,
  daylightRevision: null,
  hueStatus: null,
  dirigeraStatus: null,
  // 'connecting' until the first open, then 'live' or 'reconnecting'.
  connection: 'connecting',
  lastHeartbeat: null,
  // Slices a live SSE event has already set: a slower initial GET must not overwrite them.
  live: {},
  // 'auto' | 'theater' | 'rules'; see lib/view.js.
  view: 'auto',
};

/** Merge two lists of events by id, newest first, capped. */
export function mergeHistory(current, incoming) {
  const byId = new Map();
  [...current, ...incoming].forEach((event) => byId.set(event.id, event));
  return [...byId.values()].sort((a, b) => b.id - a.id).slice(0, HISTORY_LIMIT);
}

function isMedia(event) {
  return typeof event.event === 'string' && event.event.startsWith('media.');
}

/**
 * Whether a revision from the server is newer than the one held. A new `bootId` is a restarted server, whose
 * numbering began again, so it is adopted whatever its `seq`; within one run only a greater `seq` is newer, so an
 * equal one (the same snapshot again) is not. Nothing held: anything is taken. Something held: a config with no revision cannot be ordered
 * against it and is dropped (every config the server hands out carries one).
 */
export function isNewer(held, incoming) {
  if (!held) {
    return true;
  }
  if (!incoming) {
    return false;
  }
  return incoming.bootId !== held.bootId || incoming.seq > held.seq;
}

/**
 * Takes a config that is newer than the whole one shown. Its daylight block is kept as it is if a refresh has
 * already brought a newer one on its own, so the rest of the config is never lost to the report's being ahead.
 */
function adopt(state, config) {
  const revision = config.revision;
  const keepDaylight =
    Boolean(state.config?.daylight) && !isNewer(state.daylightRevision, revision);
  return {
    config: keepDaylight ? { ...config, daylight: state.config.daylight } : config,
    revision: revision ?? state.revision,
    daylightRevision: keepDaylight ? state.daylightRevision : (revision ?? state.daylightRevision),
    pendingWrite: null,
  };
}

function live(state, key, data) {
  return { ...state, [key]: data, live: { ...state.live, [key]: true } };
}

/**
 * Seed: any subset of the keys {nowPlaying, history, scenes, config, hueStatus, dirigeraStatus}, as fetched.
 * An initial seed never overwrites a slice a live event has already set; a `force` seed (after a reconnect,
 * when events were missed) does.
 * Message: one SSE `message` event. Only media events enter the history, and a media event hands the
 * display back to `auto` (a manual mode lasts only until the next event).
 */
export function reducer(state, action) {
  switch (action.type) {
    case 'seed': {
      const { history, config: seeded, ...rest } = action.data;
      const fresh = action.force
        ? rest
        : Object.fromEntries(Object.entries(rest).filter(([key]) => !state.live[key]));
      // A seeded config goes by its revision when it has one (a live event may already have shown a newer
      // one), otherwise by whether a live event has set it.
      const takeConfig =
        seeded &&
        isNewer(state.revision, seeded.revision) &&
        (seeded.revision || action.force || !state.live.config);
      return {
        ...state,
        ...fresh,
        ...(takeConfig ? adopt(state, seeded) : {}),
        history: history ? mergeHistory(state.history, history) : state.history,
      };
    }
    case 'message':
      if (!isMedia(action.event)) {
        return state;
      }
      return {
        ...state,
        history: mergeHistory(state.history, [action.event]),
        view: 'auto',
      };
    case 'now-playing':
      return live(state, 'nowPlaying', action.data);
    // A whole config from the server (an SSE event, a save's answer): the single way one is applied, and only if
    // it is newer than what is shown. Anything older, or the same one again, is dropped.
    case 'config':
      if (!isNewer(state.revision, action.data.revision)) {
        return state;
      }
      return { ...live(state, 'config', action.data), ...adopt(state, action.data) };
    case 'hue-status':
      return live(state, 'hueStatus', action.data);
    case 'dirigera-status':
      return live(state, 'dirigeraStatus', action.data);
    // A refresh of the daylight report alone, from a GET of the config: the rest of the config (maybe mid-edit) is
    // left as it is, and a write waiting to be confirmed stays rollable. Applied only if newer than the report
    // shown, and then it moves that revision forward, so a whole config the refresh overtook does not undo it.
    case 'daylight':
      if (!state.config || !isNewer(state.daylightRevision, action.revision)) {
        return state;
      }
      return {
        ...state,
        daylightRevision: action.revision,
        config: { ...state.config, daylight: action.daylight },
      };
    // An optimistic edit of the config, shown before the server confirms (the `config` event then replaces it).
    case 'config-local':
      return { ...state, config: action.config, pendingWrite: action.config };
    // A failed write: restore the previous config, but only if nothing newer (a `config` event, a seed, or a later
    // write) took over since. The daylight report as it is now is kept, not the one from before the write.
    case 'config-rollback':
      if (state.pendingWrite !== action.optimistic) {
        return state;
      }
      return {
        ...state,
        // A pending write means a config is on screen (the write set it, and anything else replacing it clears the token).
        config: state.config.daylight
          ? { ...action.previous, daylight: state.config.daylight }
          : action.previous,
        pendingWrite: null,
      };
    case 'heartbeat':
      return { ...state, lastHeartbeat: action.at };
    case 'connection':
      return { ...state, connection: action.status };
    case 'set-view':
      return { ...state, view: action.view };
    default:
      return state;
  }
}
