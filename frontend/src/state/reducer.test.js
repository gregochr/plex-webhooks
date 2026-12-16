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
        generation: 0,
        seq: 1,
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
        generation: 0,
        seq: 1,
      });
      state = reducer(state, { type: 'daylight', daylight: fresh, generation: 0, seq: 2 });

      expect(reducer(state, { type: 'config-rollback', optimistic, previous }).config).toEqual({
        v: 'server',
        daylight: fresh,
      });
    });

    it('is blocked by a real config that arrived after the refresh', () => {
      const refreshed = reducer(pending(), {
        type: 'daylight',
        daylight: fresh,
        generation: 0,
        seq: 1,
      });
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

    const after = reducer(state, {
      type: 'daylight',
      daylight: { state: 'on' },
      generation: 0,
      seq: 1,
    });

    expect(after.config).toEqual({ v: 1, daylight: { state: 'on' } });
    expect(after.live).toBe(state.live);
  });

  it('does nothing before the config has loaded', () => {
    expect(
      reducer(initialState, { type: 'daylight', daylight: { state: 'on' }, generation: 0, seq: 1 })
    ).toBe(initialState);
  });
});

describe('reducer daylight refresh ordering', () => {
  const old = { state: 'on', sun: { daylightNow: false } };
  const newer = { state: 'on', sun: { daylightNow: true } };
  const start = () => ({ ...initialState, config: { v: 1, daylight: old } });
  const refresh = (state, daylight, generation, seq = 1) =>
    reducer(state, { type: 'daylight', daylight, generation, seq });

  it('applies a refresh when no config has arrived since it was sent', () => {
    const state = start();

    expect(refresh(state, newer, state.configGeneration).config.daylight).toBe(newer);
  });

  it('counts each config from the server: an event, a seeded config and a save answer', () => {
    let state = start();
    state = reducer(state, { type: 'seed', data: { config: { v: 2, daylight: old } } });
    expect(state.configGeneration).toBe(1);
    state = reducer(state, { type: 'config', data: { v: 3, daylight: old } });
    expect(state.configGeneration).toBe(2);
    state = reducer(state, { type: 'config', data: { v: 4, daylight: old } });
    expect(state.configGeneration).toBe(3);
  });

  it('does not count a seeded config that a live one already replaced (it was not applied)', () => {
    const live = reducer(start(), { type: 'config', data: { v: 2, daylight: newer } });

    const after = reducer(live, { type: 'seed', data: { config: { v: 'stale', daylight: old } } });

    expect(after.config.v).toBe(2);
    expect(after.configGeneration).toBe(1);
  });

  it('does not count a seed of something else, or a local write or rollback', () => {
    let state = reducer(start(), { type: 'seed', data: { scenes: [] } });
    state = reducer(state, { type: 'config-local', config: { v: 'local', daylight: old } });
    state = reducer(state, {
      type: 'config-rollback',
      optimistic: state.config,
      previous: { v: 1, daylight: old },
    });

    expect(state.configGeneration).toBe(0);
  });

  it.each([
    ['an SSE config', { type: 'config', data: { v: 2, daylight: newer } }],
    ['a seeded config', { type: 'seed', data: { config: { v: 2, daylight: newer } } }],
    ['a save answer', { type: 'config', data: { v: 2, daylight: newer }, generation: 0 }],
  ])('drops a refresh sent before %s arrived, keeping the newer values', (_, arrival) => {
    const sent = start().configGeneration;
    const arrived = reducer(start(), arrival);

    const after = refresh(arrived, old, sent);

    expect(after).toBe(arrived);
    expect(after.config.daylight).toBe(newer);
  });

  it('applies a refresh sent after that config arrived', () => {
    const arrived = reducer(start(), { type: 'config', data: { v: 2, daylight: old } });

    expect(refresh(arrived, newer, arrived.configGeneration).config.daylight).toBe(newer);
  });

  it('keeps the later request when two answers land out of order', () => {
    const state = start();
    const second = refresh(state, newer, 0, 2);

    const after = refresh(second, old, 0, 1);

    expect(after).toBe(second);
    expect(after.config.daylight).toBe(newer);
    expect(after.daylightSeq).toBe(2);
  });

  it('applies a request once: the same sequence number again is dropped', () => {
    const first = refresh(start(), newer, 0, 1);

    expect(refresh(first, old, 0, 1)).toBe(first);
  });

  it('applies the earlier request when it lands first, and then the later one', () => {
    const first = refresh(start(), old, 0, 1);
    const both = refresh(first, newer, 0, 2);

    expect(first.daylightSeq).toBe(1);
    expect(both.config.daylight).toBe(newer);
  });

  it('does not count an applied refresh as a config from the server', () => {
    expect(refresh(start(), newer, 0).configGeneration).toBe(0);
  });
});

describe('reducer save answers', () => {
  const mine = { v: 'mine', daylight: { state: 'on', sun: null } };
  const theirs = { v: 'theirs', daylight: { state: 'on', sun: { daylightNow: true } } };
  const start = () => ({ ...initialState, config: { v: 'before' } });
  const answer = (state, data, generation) => reducer(state, { type: 'config', data, generation });

  it('applies an answer when no config arrived while the save was out, and counts it', () => {
    const state = start();

    const after = answer(state, mine, state.configGeneration);

    expect(after.config).toBe(mine);
    expect(after.configGeneration).toBe(1);
    expect(after.live.config).toBe(true);
  });

  it('drops an answer when an SSE config arrived while the save was out', () => {
    const sent = start().configGeneration;
    const arrived = reducer(start(), { type: 'config', data: theirs });

    const after = answer(arrived, mine, sent);

    expect(after).toBe(arrived);
    expect(after.config).toBe(theirs);
    expect(after.configGeneration).toBe(1);
  });

  it('drops an answer when a seeded config arrived while the save was out', () => {
    const sent = start().configGeneration;
    const arrived = reducer(start(), { type: 'seed', data: { config: theirs } });

    expect(answer(arrived, mine, sent).config).toBe(theirs);
  });

  it('drops an answer that a previous answer overtook, and applies one sent after it', () => {
    const first = answer(start(), mine, 0);

    expect(answer(first, theirs, 0)).toBe(first);
    expect(answer(first, theirs, first.configGeneration).config).toBe(theirs);
  });

  it('always applies an event, which carries no generation', () => {
    const state = { ...start(), configGeneration: 7 };

    expect(reducer(state, { type: 'config', data: theirs }).config).toBe(theirs);
  });

  it('clears a pending write when its answer is applied, and keeps it when the answer is dropped', () => {
    const written = reducer(start(), { type: 'config-local', config: { v: 'local' } });
    const dropped = answer(
      reducer(written, { type: 'daylight', daylight: {}, generation: 99, seq: 1 }),
      mine,
      99
    );

    expect(dropped.pendingWrite).toEqual({ v: 'local' });
    expect(answer(written, mine, 0).pendingWrite).toBeNull();
  });
});
