import { describe, expect, it } from 'vitest';
import { describeEvent } from './events';

describe('describeEvent', () => {
  it('describes a history item for the views', () => {
    const at = new Date(2024, 0, 15, 21, 43, 31).toISOString();
    const item = describeEvent(
      { id: 7, timestamp: at, event: 'media.play', mediaType: 'movie', title: 'Heat' },
      null
    );
    expect(item).toMatchObject({ id: 7, time: '21:43:31', name: 'media.play', title: 'Heat' });
  });

  it('gives an empty name when the event carries none', () => {
    expect(describeEvent({ id: 8, mediaType: 'movie', title: 'Heat' }, null).name).toBe('');
  });
});
