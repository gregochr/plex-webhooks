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
