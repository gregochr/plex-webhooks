import { afterEach, describe, expect, it, vi } from 'vitest';
import { renderHook } from '@testing-library/react';
import { useConfigActions } from './useConfigActions';

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('useConfigActions with a config that has no rules yet', () => {
  it("writes a type's first rule from an empty map, for a cell and for a phrase", async () => {
    const fetchSpy = vi.fn(() => Promise.resolve(new Response('', { status: 200 })));
    vi.stubGlobal('fetch', fetchSpy);
    const dispatch = vi.fn();
    const config = { hueIntegrationEnabled: true };
    const { result } = renderHook(() => useConfigActions({ config, scenes: null, dispatch }));

    await result.current.toggleCell('movie', 'play');
    await result.current.toggleRule('movie', 'start');

    expect(dispatch).toHaveBeenNthCalledWith(1, {
      type: 'config-local',
      config: { ...config, plexCommands: { movie: { 'plex.movie-play-enabled': true } } },
    });
    expect(dispatch).toHaveBeenNthCalledWith(2, {
      type: 'config-local',
      config: {
        ...config,
        plexCommands: {
          movie: { 'plex.movie-play-enabled': true, 'plex.movie-resume-enabled': true },
        },
      },
    });
    expect(fetchSpy).toHaveBeenCalledTimes(2);
  });
});

describe('useConfigActions cycling scenes', () => {
  it('writes nothing when there is no scene to cycle to', async () => {
    const fetchSpy = vi.fn();
    vi.stubGlobal('fetch', fetchSpy);
    const dispatch = vi.fn();
    const { result } = renderHook(() =>
      useConfigActions({ config: { hueIntegrationEnabled: true }, scenes: null, dispatch })
    );

    await expect(result.current.cycleScene('start')).resolves.toBeUndefined();

    expect(fetchSpy).not.toHaveBeenCalled();
    expect(dispatch).not.toHaveBeenCalled();
  });
});

describe('useConfigActions without a config', () => {
  it('writes nothing for a rule toggle before the config has loaded', async () => {
    const fetchSpy = vi.fn();
    vi.stubGlobal('fetch', fetchSpy);
    const dispatch = vi.fn();
    const { result } = renderHook(() => useConfigActions({ config: null, scenes: null, dispatch }));

    await expect(result.current.toggleRule('movie', 'play')).resolves.toBeUndefined();

    expect(fetchSpy).not.toHaveBeenCalled();
    expect(dispatch).not.toHaveBeenCalled();
  });
});

describe('useConfigActions refreshing the daylight report and saving it', () => {
  const json = (data) => new Response(JSON.stringify(data), { status: 200 });
  const revision = { bootId: 'b1', seq: 7 };
  const fresh = { daylight: { state: 'on', sun: { daylightNow: false } }, revision };
  const setup = (fetchSpy) => {
    vi.stubGlobal('fetch', fetchSpy);
    const dispatch = vi.fn();
    const { result } = renderHook(() =>
      useConfigActions({ config: { v: 1 }, scenes: null, dispatch })
    );
    return { dispatch, actions: result.current };
  };

  it('sends only the daylight block, with the revision of the config it came in', async () => {
    const fetchSpy = vi.fn(() => Promise.resolve(json({ ...fresh, other: 1 })));
    const { dispatch, actions } = setup(fetchSpy);

    await actions.refreshDaylight();

    expect(fetchSpy).toHaveBeenCalledWith('/api/config', expect.anything());
    expect(dispatch).toHaveBeenCalledOnce();
    expect(dispatch).toHaveBeenCalledWith({
      type: 'daylight',
      daylight: fresh.daylight,
      revision,
    });
  });

  it.each([
    ['the fetch fails', () => Promise.resolve(new Response('', { status: 500 }))],
    ['it has no daylight block', () => Promise.resolve(json({ revision }))],
    ['it has no revision', () => Promise.resolve(json({ daylight: fresh.daylight }))],
    ['it has no body', () => Promise.resolve(new Response('', { status: 200 }))],
  ])('changes nothing when %s', async (_, answer) => {
    const { dispatch, actions } = setup(vi.fn(answer));

    await actions.refreshDaylight();

    expect(dispatch).not.toHaveBeenCalled();
  });

  it("hands a save's answer to the reducer as it is, to be ordered by its revision", async () => {
    const answer = { saved: true, revision };
    const { dispatch, actions } = setup(vi.fn(() => Promise.resolve(json(answer))));

    await expect(actions.saveDaylight({ enabled: true })).resolves.toEqual(answer);

    expect(dispatch).toHaveBeenCalledOnce();
    expect(dispatch).toHaveBeenCalledWith({ type: 'config', data: answer });
  });

  it('dispatches through the dispatch of the latest render', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(() => Promise.resolve(json({ ...fresh, saved: true })))
    );
    const first = vi.fn();
    const second = vi.fn();
    const { result, rerender } = renderHook(
      ({ dispatch }) => useConfigActions({ config: { v: 1 }, scenes: null, dispatch }),
      { initialProps: { dispatch: first } }
    );
    rerender({ dispatch: second });

    await result.current.refreshDaylight();
    await result.current.saveDaylight({ enabled: true });

    expect(first).not.toHaveBeenCalled();
    expect(second).toHaveBeenCalledTimes(2);
  });

  it('rejects a refused save and dispatches nothing', async () => {
    const { dispatch, actions } = setup(
      vi.fn(() => Promise.resolve(new Response('', { status: 400 })))
    );

    await expect(actions.saveDaylight({ enabled: true })).rejects.toBeDefined();

    expect(dispatch).not.toHaveBeenCalled();
  });
});
