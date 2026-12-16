import { describe, expect, it } from 'vitest';
import { HISTORY_LIMIT, initialState, mergeHistory, reducer } from './reducer';

const media = (id, event = 'media.play') => ({ id, event, title: `T${id}` });

describe('reducer', () => {
  it('seeds only the keys it is given and leaves the rest', () => {
    const state = reducer(initialState, { type: 'seed', data: { config: { a: 1 } } });
    expect(state.config).toEqual({ a: 1 });
    expect(state.history).toEqual([]);
    expect(state.scenes).toBeNull();
  });

  it('seeds the history newest first and merges with events already received', () => {
    const live = reducer(initialState, { type: 'message', event: media(5) });
    const state = reducer(live, {
      type: 'seed',
      data: { history: [media(5), media(4), media(3)] },
    });
    expect(state.history.map((e) => e.id)).toEqual([5, 4, 3]);
  });

  it('an initial seed does not overwrite a slice a live event already set; a forced seed does', () => {
    const live = reducer(initialState, { type: 'now-playing', data: { state: 'Playing' } });
    const initial = reducer(live, {
      type: 'seed',
      data: { nowPlaying: { state: 'Idle' }, config: { a: 1 } },
    });
    expect(initial.nowPlaying).toEqual({ state: 'Playing' });
    expect(initial.config).toEqual({ a: 1 });

    const forced = reducer(live, {
      type: 'seed',
      data: { nowPlaying: { state: 'Paused' } },
      force: true,
    });
    expect(forced.nowPlaying).toEqual({ state: 'Paused' });
  });

  it('prepends a media message and resets a manual view to auto', () => {
    const manual = reducer(initialState, { type: 'set-view', view: 'theater' });
    const state = reducer(manual, { type: 'message', event: media(1) });
    expect(state.history).toHaveLength(1);
    expect(state.view).toBe('auto');
  });

  it('ignores a non-media message: not stored, view untouched', () => {
    const manual = reducer(initialState, { type: 'set-view', view: 'rules' });
    expect(reducer(manual, { type: 'message', event: media(2, 'library.new') })).toBe(manual);
    expect(reducer(manual, { type: 'message', event: { id: 3 } })).toBe(manual);
  });

  it('does not duplicate an event delivered twice', () => {
    const once = reducer(initialState, { type: 'message', event: media(1) });
    const twice = reducer(once, { type: 'message', event: media(1) });
    expect(twice.history).toHaveLength(1);
  });

  it('caps the history', () => {
    const many = Array.from({ length: HISTORY_LIMIT + 10 }, (_, i) => media(i));
    expect(mergeHistory([], many)).toHaveLength(HISTORY_LIMIT);
    expect(mergeHistory([], many)[0].id).toBe(HISTORY_LIMIT + 9);
  });

  it.each([
    ['now-playing', 'nowPlaying'],
    ['config', 'config'],
    ['hue-status', 'hueStatus'],
    ['dirigera-status', 'dirigeraStatus'],
  ])('replaces %s data', (type, key) => {
    const state = reducer(initialState, { type, data: { x: 1 } });
    expect(state[key]).toEqual({ x: 1 });
  });

  it('records heartbeat, connection and view', () => {
    expect(reducer(initialState, { type: 'heartbeat', at: 7 }).lastHeartbeat).toBe(7);
    expect(reducer(initialState, { type: 'connection', status: 'live' }).connection).toBe('live');
    expect(reducer(initialState, { type: 'set-view', view: 'rules' }).view).toBe('rules');
  });

  it('shows an optimistic config and rolls it back when it is still the one on screen', () => {
    const previous = { v: 'server' };
    const optimistic = { v: 'local' };
    const local = reducer(
      { ...initialState, config: previous },
      { type: 'config-local', config: optimistic }
    );
    expect(local.config).toBe(optimistic);
    expect(reducer(local, { type: 'config-rollback', optimistic, previous }).config).toBe(previous);
  });

  it('does not roll back over a newer config that arrived meanwhile', () => {
    const optimistic = { v: 'local' };
    const written = reducer(
      { ...initialState, config: { v: 'server' } },
      { type: 'config-local', config: optimistic }
    );
    const newer = reducer(written, { type: 'config', data: { v: 'other dashboard' } });
    const after = reducer(newer, {
      type: 'config-rollback',
      optimistic,
      previous: { v: 'server' },
    });
    expect(after.config).toEqual({ v: 'other dashboard' });
  });

  describe('a rollback after a daylight refresh', () => {
    const previous = { v: 'server', daylight: { state: 'on', sun: { daylightNow: false } } };
    const optimistic = { v: 'local', daylight: previous.daylight };
    const fresh = { state: 'on', sun: { daylightNow: true } };
    const pending = () =>
      reducer({ ...initialState, config: previous }, { type: 'config-local', config: optimistic });

    it('restores the matrix and keeps the refreshed daylight block', () => {
      const refreshed = reducer(pending(), { type: 'daylight', daylight: fresh });
      expect(refreshed.config.v).toBe('local');

      const after = reducer(refreshed, { type: 'config-rollback', optimistic, previous });

      expect(after.config).toEqual({ v: 'server', daylight: fresh });
    });

    it('may follow several refreshes', () => {
      let state = pending();
      state = reducer(state, { type: 'daylight', daylight: { state: 'on', sun: null } });
      state = reducer(state, { type: 'daylight', daylight: fresh });

      expect(reducer(state, { type: 'config-rollback', optimistic, previous }).config).toEqual({
        v: 'server',
        daylight: fresh,
      });
    });

    it('is blocked by a real config that arrived after the refresh', () => {
      const refreshed = reducer(pending(), { type: 'daylight', daylight: fresh });
      const server = { v: 'other dashboard', daylight: fresh };
      const newer = reducer(refreshed, { type: 'config', data: server });

      expect(reducer(newer, { type: 'config-rollback', optimistic, previous })).toBe(newer);
      expect(newer.config).toBe(server);
    });

    it('is blocked by a seeded config, but not by a seed of something else', () => {
      const server = { v: 'seeded' };
      const seeded = reducer(pending(), { type: 'seed', data: { config: server } });
      expect(reducer(seeded, { type: 'config-rollback', optimistic, previous }).config).toBe(
        server
      );

      const other = reducer(pending(), { type: 'seed', data: { scenes: [] } });
      expect(reducer(other, { type: 'config-rollback', optimistic, previous }).config).toEqual(
        previous
      );
    });

    it('is blocked by a later write, and the later write can still roll back to the earlier one', () => {
      const second = { v: 'second', daylight: previous.daylight };
      const both = reducer(pending(), { type: 'config-local', config: second });

      expect(reducer(both, { type: 'config-rollback', optimistic, previous })).toBe(both);
      expect(
        reducer(both, { type: 'config-rollback', optimistic: second, previous: optimistic }).config
      ).toEqual(optimistic);
    });

    it('rolls back only once', () => {
      const once = reducer(pending(), { type: 'config-rollback', optimistic, previous });

      expect(reducer(once, { type: 'config-rollback', optimistic, previous })).toBe(once);
      expect(once.pendingWrite).toBeNull();
    });

    it('restores the previous config as it was when there is no daylight block to keep', () => {
      const bare = { v: 'server' };
      const local = reducer(
        { ...initialState, config: bare },
        { type: 'config-local', config: { v: 'local' } }
      );

      expect(
        reducer(local, { type: 'config-rollback', optimistic: local.pendingWrite, previous: bare })
          .config
      ).toBe(bare);
    });
  });

  it('returns the same state for an unknown action', () => {
    expect(reducer(initialState, { type: 'nope' })).toBe(initialState);
  });
});

describe('reducer daylight refresh', () => {
  it('replaces only the daylight block of the config', () => {
    const state = { ...initialState, config: { v: 1, daylight: { state: 'off' } } };

    const after = reducer(state, { type: 'daylight', daylight: { state: 'on' } });

    expect(after.config).toEqual({ v: 1, daylight: { state: 'on' } });
    expect(after.live).toBe(state.live);
  });

  it('does nothing before the config has loaded', () => {
    expect(reducer(initialState, { type: 'daylight', daylight: { state: 'on' } })).toBe(
      initialState
    );
  });
});
