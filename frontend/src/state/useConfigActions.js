import { useCallback, useRef, useState } from 'react';
import { apiGet, apiWrite } from '../api/http';
import { SCENE_KEYS, sceneSlot } from '../lib/scenes';
import { toggleEvent, toggleGroup } from '../lib/rules';

/**
 * The admin writes of the dashboard, all optimistic: the config is updated at once, and put back if the
 * server refuses or the sign-in dialog is cancelled. `failed` is true after such a rollback until the next write.
 */
export function useConfigActions({ config, scenes, dispatch, configGeneration }) {
  const [failed, setFailed] = useState(false);
  const savesInFlight = useRef(0);
  const refreshSeq = useRef(0);

  const commit = useCallback(
    async (optimistic, path, body) => {
      const previous = config;
      setFailed(false);
      dispatch({ type: 'config-local', config: optimistic });
      try {
        await apiWrite(path, { body });
      } catch {
        dispatch({ type: 'config-rollback', optimistic, previous });
        setFailed(true);
      }
    },
    [config, dispatch]
  );

  /** Makes `sceneId` the start or stop scene. */
  const setScene = useCallback(
    (slot, sceneId) => {
      const current = {
        start: sceneSlot(scenes, config, 'start').id,
        stop: sceneSlot(scenes, config, 'stop').id,
      };
      return commit(
        { ...config, scenes: { ...current, [slot]: sceneId } },
        '/api/config/hue-scene',
        {
          key: SCENE_KEYS[slot],
          sceneId,
        }
      );
    },
    [commit, config, scenes]
  );

  /** Moves the start or stop scene to the next one in the cycle. */
  const cycleScene = useCallback(
    (slot) => {
      const next = sceneSlot(scenes, config, slot).next;
      return next === null ? Promise.resolve() : setScene(slot, next);
    },
    [config, scenes, setScene]
  );

  /** Writes a media type's full map of switches, optimistically. */
  const writeMap = useCallback(
    (type, map) =>
      commit(
        { ...config, plexCommands: { ...config.plexCommands, [type]: map } },
        `/api/config/plex-commands/${type}`,
        map
      ),
    [commit, config]
  );

  /** Flips one event of a media type (the Config matrix). */
  const toggleCell = useCallback(
    (type, event) => writeMap(type, toggleEvent(config.plexCommands?.[type], type, event)),
    [config, writeMap]
  );

  /** Turns the Hue integration on or off. */
  const setHueEnabled = useCallback(
    (enabled) =>
      config
        ? commit({ ...config, hueIntegrationEnabled: enabled }, '/api/config/hue-enabled', {
            enabled,
          })
        : Promise.resolve(),
    [commit, config]
  );

  /**
   * Saves the daylight gate's settings. Not optimistic: the server checks them, and its answer (the new config,
   * with the gate's state and today's sun) replaces the config, unless another config from the server arrived while
   * the request was out (the reducer drops it then: that one is newer, or is this very save's own event). Rejects when it refuses or the sign-in is cancelled.
   */
  const saveDaylight = useCallback(
    async (body) => {
      const generation = configGeneration;
      savesInFlight.current += 1;
      try {
        const saved = await apiWrite('/api/config/daylight', { body });
        dispatch({ type: 'config', data: saved, generation });
        return saved;
      } finally {
        savesInFlight.current -= 1;
      }
    },
    [dispatch, configGeneration]
  );

  /**
   * Re-reads the daylight report (state, today's sun, whether it is light now), which goes stale as the day
   * moves on. Only the `daylight` block is taken, and the reducer drops the answer if a config from the server
   * (an event, or a save's answer) arrived since the request was sent, or a later request was applied first.
   * Nothing is fetched while a save is in flight. A failed fetch changes nothing.
   */
  const refreshDaylight = useCallback(async () => {
    if (savesInFlight.current > 0) {
      return;
    }
    refreshSeq.current += 1;
    const seq = refreshSeq.current;
    let fresh;
    try {
      fresh = await apiGet('/api/config');
    } catch {
      return;
    }
    if (fresh?.daylight) {
      dispatch({ type: 'daylight', daylight: fresh.daylight, generation: configGeneration, seq });
    }
  }, [dispatch, configGeneration]);

  /** Flips a phrase of a media type's rule; the write carries the type's full map. */
  const toggleRule = useCallback(
    (type, group) => {
      if (!config) {
        return Promise.resolve();
      }
      return writeMap(type, toggleGroup(config.plexCommands?.[type], type, group));
    },
    [config, writeMap]
  );

  return {
    cycleScene,
    setScene,
    toggleRule,
    toggleCell,
    setHueEnabled,
    saveDaylight,
    refreshDaylight,
    failed,
  };
}
