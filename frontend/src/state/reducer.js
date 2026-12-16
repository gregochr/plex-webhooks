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
  // How many configs the server has sent (an SSE `config`, a seeded config, a save's answer). A report fetched
  // on its own is applied only if no config arrived since the request left, so an older answer can never replace
  // a newer one, whatever order they land in. `daylightSeq` is the latest such report applied, so two of them
  // landing out of order keep the later request's.
  configGeneration: 0,
  daylightSeq: 0,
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
      const { history, ...rest } = action.data;
      const fresh = action.force
        ? rest
        : Object.fromEntries(Object.entries(rest).filter(([key]) => !state.live[key]));
      return {
        ...state,
        ...fresh,
        // A config the server sent is newer than any write still waiting: its rollback must not undo it.
        pendingWrite: fresh.config ? null : state.pendingWrite,
        configGeneration: fresh.config ? state.configGeneration + 1 : state.configGeneration,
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
    // A `generation` (a save's answer carries the one it was sent at) is applied only if no other config from the
    // server has arrived since: that one is newer, or carries the same values. An SSE config has none: always applied.
    case 'config':
      if (action.generation !== undefined && action.generation !== state.configGeneration) {
        return state;
      }
      return {
        ...live(state, 'config', action.data),
        pendingWrite: null,
        configGeneration: state.configGeneration + 1,
      };
    case 'hue-status':
      return live(state, 'hueStatus', action.data);
    case 'dirigera-status':
      return live(state, 'dirigeraStatus', action.data);
    // A refresh of the daylight report alone: the rest of the config (maybe mid-edit) is left as it is, and a
    // write waiting to be confirmed stays rollable. `generation` is the config generation when the request was
    // sent and `seq` its number: dropped if a config has arrived since (it is newer), or a later request has
    // already been applied.
    case 'daylight':
      if (
        !state.config ||
        action.generation !== state.configGeneration ||
        action.seq <= state.daylightSeq
      ) {
        return state;
      }
      return {
        ...state,
        daylightSeq: action.seq,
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
