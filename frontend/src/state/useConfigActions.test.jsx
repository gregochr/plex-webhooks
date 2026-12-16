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

describe('useConfigActions refreshing the daylight report', () => {
  const json = (data) => new Response(JSON.stringify(data), { status: 200 });
  const fresh = { daylight: { state: 'on', sun: { daylightNow: false } } };
  const setup = (fetchSpy) => {
    vi.stubGlobal('fetch', fetchSpy);
    const dispatch = vi.fn();
    const { result } = renderHook(() =>
      useConfigActions({ config: { v: 1 }, scenes: null, dispatch })
    );
    return { dispatch, actions: result.current };
  };
  const deferred = () => {
    let resolve;
    const promise = new Promise((r) => {
      resolve = r;
    });
    return { promise, resolve };
  };

  it('puts only the daylight block into the config', async () => {
    const fetchSpy = vi.fn(() => Promise.resolve(json({ ...fresh, other: 1 })));
    const { dispatch, actions } = setup(fetchSpy);

    await actions.refreshDaylight();

    expect(fetchSpy).toHaveBeenCalledWith('/api/config', expect.anything());
    expect(dispatch).toHaveBeenCalledOnce();
    expect(dispatch).toHaveBeenCalledWith({ type: 'daylight', daylight: fresh.daylight });
  });

  it('changes nothing when the fetch fails or has no daylight block', async () => {
    const failing = setup(vi.fn(() => Promise.resolve(new Response('', { status: 500 }))));
    await failing.actions.refreshDaylight();
    const empty = setup(vi.fn(() => Promise.resolve(json({}))));
    await empty.actions.refreshDaylight();

    expect(failing.dispatch).not.toHaveBeenCalled();
    expect(empty.dispatch).not.toHaveBeenCalled();
  });

  it('fetches nothing while a save is in flight, and the save result is kept', async () => {
    const put = deferred();
    const fetchSpy = vi.fn((url) =>
      url === '/api/config/daylight' ? put.promise : Promise.resolve(json(fresh))
    );
    const { dispatch, actions } = setup(fetchSpy);

    const saving = actions.saveDaylight({ enabled: true });
    await actions.refreshDaylight();
    expect(fetchSpy).toHaveBeenCalledTimes(1);

    put.resolve(json({ saved: true }));
    await saving;
    expect(dispatch).toHaveBeenCalledOnce();
    expect(dispatch).toHaveBeenCalledWith({ type: 'config', data: { saved: true } });
  });

  it('drops an answer that a save started after the request overtook', async () => {
    const get = deferred();
    const put = deferred();
    const fetchSpy = vi.fn((url) => (url === '/api/config' ? get.promise : put.promise));
    const { dispatch, actions } = setup(fetchSpy);

    const refreshing = actions.refreshDaylight();
    const saving = actions.saveDaylight({ enabled: true });
    get.resolve(json(fresh));
    await refreshing;
    put.resolve(json({ saved: true }));
    await saving;

    expect(dispatch).toHaveBeenCalledOnce();
    expect(dispatch).toHaveBeenCalledWith({ type: 'config', data: { saved: true } });
  });

  it('drops an answer when a save started and finished while it was on the way', async () => {
    const get = deferred();
    const fetchSpy = vi.fn((url) =>
      url === '/api/config' ? get.promise : Promise.resolve(json({ saved: true }))
    );
    const { dispatch, actions } = setup(fetchSpy);

    const refreshing = actions.refreshDaylight();
    await actions.saveDaylight({ enabled: true });
    get.resolve(json(fresh));
    await refreshing;

    expect(dispatch).toHaveBeenCalledOnce();
    expect(dispatch).toHaveBeenCalledWith({ type: 'config', data: { saved: true } });
  });

  it('counts a refused save as finished, so refreshing works again', async () => {
    const fetchSpy = vi.fn((url) =>
      url === '/api/config/daylight'
        ? Promise.resolve(new Response('', { status: 400 }))
        : Promise.resolve(json(fresh))
    );
    const { dispatch, actions } = setup(fetchSpy);

    await expect(actions.saveDaylight({ enabled: true })).rejects.toBeDefined();
    await actions.refreshDaylight();

    expect(dispatch).toHaveBeenCalledWith({ type: 'daylight', daylight: fresh.daylight });
  });
});
