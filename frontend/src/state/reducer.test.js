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
      const refreshed = reducer(pending(), {
        type: 'daylight',
        daylight: fresh,
        revision: { bootId: 'b', seq: 1 },
      });
      expect(refreshed.config.v).toBe('local');

      const after = reducer(refreshed, { type: 'config-rollback', optimistic, previous });

      expect(after.config).toEqual({ v: 'server', daylight: fresh });
    });

    it('may follow several refreshes', () => {
      let state = pending();
      state = reducer(state, {
        type: 'daylight',
        daylight: { state: 'on', sun: null },
        revision: { bootId: 'b', seq: 1 },
      });
      state = reducer(state, {
        type: 'daylight',
        daylight: fresh,
        revision: { bootId: 'b', seq: 2 },
      });

      expect(reducer(state, { type: 'config-rollback', optimistic, previous }).config).toEqual({
        v: 'server',
        daylight: fresh,
      });
    });

    it('is blocked by a real config that arrived after the refresh', () => {
      const refreshed = reducer(pending(), {
        type: 'daylight',
        daylight: fresh,
        revision: { bootId: 'b', seq: 1 },
      });
      const server = { v: 'other dashboard', daylight: fresh, revision: { bootId: 'b', seq: 2 } };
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

    const after = reducer(state, {
      type: 'daylight',
      daylight: { state: 'on' },
      revision: { bootId: 'b', seq: 1 },
    });

    expect(after.config).toEqual({ v: 1, daylight: { state: 'on' } });
    expect(after.live).toBe(state.live);
  });

  it('does nothing before the config has loaded', () => {
    expect(
      reducer(initialState, {
        type: 'daylight',
        daylight: { state: 'on' },
        revision: { bootId: 'b', seq: 1 },
      })
    ).toBe(initialState);
  });
});

describe('reducer config revisions', () => {
  const rev = (seq, bootId = 'b1') => ({ bootId, seq });
  const day = (label) => ({ state: 'on', sun: { label } });
  const cfg = (seq, v, label = 'd', bootId = 'b1') => ({
    v,
    daylight: day(label),
    revision: rev(seq, bootId),
  });
  const shown = (seq = 5) => ({
    ...initialState,
    config: cfg(seq, 'shown', 'shown-day'),
    revision: rev(seq),
    daylightRevision: rev(seq),
  });
  const sse = (state, data) => reducer(state, { type: 'config', data });
  const refresh = (state, seq, label, bootId = 'b1') =>
    reducer(state, { type: 'daylight', daylight: day(label), revision: rev(seq, bootId) });

  it('applies a newer config and takes its revision', () => {
    const after = sse(shown(), cfg(6, 'newer'));

    expect(after.config.v).toBe('newer');
    expect(after.revision).toEqual(rev(6));
    expect(after.daylightRevision).toEqual(rev(6));
    expect(after.live.config).toBe(true);
  });

  it('drops an older SSE config after a newer save answer, keeping the answer (the dispatcher case)', () => {
    const answered = sse(shown(), cfg(8, 'save answer', 'answer-day'));

    const after = sse(answered, cfg(7, 'older event', 'event-day'));

    expect(after).toBe(answered);
    expect(after.config.v).toBe('save answer');
  });

  it('applies a newer SSE config after an older save answer', () => {
    const answered = sse(shown(), cfg(6, 'save answer'));

    expect(sse(answered, cfg(7, 'newer event')).config.v).toBe('newer event');
  });

  it('drops a config with the same revision, so each config is applied once', () => {
    const state = shown();

    expect(sse(state, cfg(5, 'again'))).toBe(state);
  });

  it('adopts a config of another boot id even with a lower seq (the server restarted)', () => {
    const restarted = sse(shown(40), cfg(1, 'after restart', 'd', 'b2'));

    expect(restarted.config.v).toBe('after restart');
    expect(restarted.revision).toEqual(rev(1, 'b2'));
    expect(sse(restarted, cfg(2, 'next', 'd', 'b2')).config.v).toBe('next');
    expect(sse(restarted, cfg(39, 'from before', 'd', 'b1')).config.v).toBe('from before');
  });

  it('drops a config that carries no revision once a revision is held', () => {
    const state = shown();

    expect(sse(state, { v: 'unnumbered', daylight: day('x') })).toBe(state);
  });

  it('takes a config that carries no revision while none is held, and holds no revision then', () => {
    const after = sse({ ...initialState }, { v: 'unnumbered', daylight: day('x') });

    expect(after.config.v).toBe('unnumbered');
    expect(after.revision).toBeNull();
  });

  it('applies a seeded config only if it is newer than what is shown', () => {
    const live = sse(shown(), cfg(9, 'live'));

    expect(reducer(live, { type: 'seed', data: { config: cfg(8, 'seeded older') } }).config).toBe(
      live.config
    );
    expect(
      reducer(live, { type: 'seed', data: { config: cfg(10, 'seeded newer') } }).config.v
    ).toBe('seeded newer');
  });

  it('takes a seeded config with a newer revision even where a live event had set one', () => {
    const live = sse({ ...initialState }, { v: 'unnumbered live' });

    const after = reducer(live, { type: 'seed', data: { config: cfg(3, 'seeded') } });

    expect(after.config.v).toBe('seeded');
    expect(after.revision).toEqual(rev(3));
  });

  it('keeps the live rule for a seeded config that carries no revision while none is held', () => {
    const live = sse({ ...initialState }, { v: 'live' });

    expect(reducer(live, { type: 'seed', data: { config: { v: 'seeded' } } }).config).toBe(
      live.config
    );
    expect(
      reducer(live, { type: 'seed', data: { config: { v: 'forced' } }, force: true }).config.v
    ).toBe('forced');
  });

  it('drops a seeded config that carries no revision once a revision is held, even a forced one', () => {
    const state = shown();

    expect(reducer(state, { type: 'seed', data: { config: { v: 'seeded' } } }).config).toBe(
      state.config
    );
    expect(
      reducer(state, { type: 'seed', data: { config: { v: 'forced' } }, force: true }).config
    ).toBe(state.config);
  });

  it('drops a daylight refresh that carries no revision once one is held', () => {
    const state = shown();

    expect(reducer(state, { type: 'daylight', daylight: day('x') })).toBe(state);
  });

  it('applies a daylight refresh only if its revision is newer than the report shown', () => {
    const state = shown();

    expect(refresh(state, 6, 'fresh').config.daylight).toEqual(day('fresh'));
    expect(refresh(state, 4, 'older')).toBe(state);
    expect(refresh(state, 5, 'same')).toBe(state);
  });

  it('drops a refresh older than a whole config that arrived after it was sent', () => {
    const answered = sse(shown(), cfg(8, 'answer', 'answer-day'));

    const after = refresh(answered, 7, 'older refresh');

    expect(after).toBe(answered);
    expect(after.config.daylight).toEqual(day('answer-day'));
  });

  it('replaces only the daylight block, moves only the report revision, and leaves a pending write', () => {
    const written = reducer(shown(), {
      type: 'config-local',
      config: { ...shown().config, v: 'local' },
    });

    const after = refresh(written, 7, 'fresh');

    expect(after.config.v).toBe('local');
    expect(after.revision).toEqual(rev(5));
    expect(after.daylightRevision).toEqual(rev(7));
    expect(after.pendingWrite).toBe(written.pendingWrite);
  });

  it('does not lose a whole config that a refresh overtook: the rest is taken, the newer report kept', () => {
    const refreshed = refresh(shown(), 7, 'refresh-day');

    const after = sse(refreshed, cfg(6, 'matrix change', 'event-day'));

    expect(after.config.v).toBe('matrix change');
    expect(after.config.daylight).toEqual(day('refresh-day'));
    expect(after.revision).toEqual(rev(6));
    expect(after.daylightRevision).toEqual(rev(7));
  });

  it('takes the daylight block of a whole config newer than the refresh', () => {
    const after = sse(refresh(shown(), 7, 'refresh-day'), cfg(8, 'newest', 'event-day'));

    expect(after.config.daylight).toEqual(day('event-day'));
    expect(after.daylightRevision).toEqual(rev(8));
  });

  it('adopts a refresh of another boot id even with a lower seq', () => {
    expect(refresh(shown(40), 1, 'after restart', 'b2').config.daylight).toEqual(
      day('after restart')
    );
  });

  it('does nothing with a refresh before the config has loaded', () => {
    expect(refresh(initialState, 1, 'x')).toBe(initialState);
  });

  it('clears a pending write when a newer config is applied, and keeps it when one is dropped', () => {
    const written = reducer(shown(), { type: 'config-local', config: { v: 'local' } });

    expect(sse(written, cfg(6, 'newer')).pendingWrite).toBeNull();
    expect(sse(written, cfg(5, 'same')).pendingWrite).toEqual({ v: 'local' });
  });
});
