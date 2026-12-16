import { describe, expect, it } from 'vitest';
import { KEYS, bodyFrom, draftFrom, fieldOf, hasChanges, problemsFor, stateText } from './daylight';

const on = (overrides = {}) => ({
  enabled: true,
  latitude: '10.5',
  longitude: '20.5',
  offsetMinutes: '',
  zone: '',
  ...overrides,
});

describe('draftFrom', () => {
  it('copies the saved block', () => {
    expect(
      draftFrom({
        enabled: true,
        latitude: '1',
        longitude: '2',
        offsetMinutes: '3',
        zone: 'UTC',
        state: 'on',
      })
    ).toEqual({ enabled: true, latitude: '1', longitude: '2', offsetMinutes: '3', zone: 'UTC' });
  });

  it('is off with empty text when nothing is saved or the block is missing', () => {
    const empty = { enabled: false, latitude: '', longitude: '', offsetMinutes: '', zone: '' };
    expect(draftFrom(undefined)).toEqual(empty);
    expect(draftFrom({})).toEqual(empty);
    expect(draftFrom({ enabled: 'true' })).toEqual(empty);
  });
});

describe('problemsFor', () => {
  it('finds no problem with good values, with the offset and zone left blank', () => {
    expect(problemsFor(on())).toEqual({});
  });

  it('finds none when switched off, whatever is typed', () => {
    expect(
      problemsFor({
        enabled: false,
        latitude: 'north',
        longitude: '',
        offsetMinutes: '-4',
        zone: 'no where',
      })
    ).toEqual({});
  });

  it.each([
    ['latitude', '', 'Latitude is required.'],
    ['latitude', '   ', 'Latitude is required.'],
    ['latitude', 'north', 'Latitude must be a number.'],
    ['latitude', '1,5', 'Latitude must be a number.'],
    ['latitude', '65.1', 'Latitude must be between -65 and 65.'],
    ['latitude', '-65.1', 'Latitude must be between -65 and 65.'],
    ['longitude', '', 'Longitude is required.'],
    ['longitude', 'east', 'Longitude must be a number.'],
    ['longitude', '180.1', 'Longitude must be between -180 and 180.'],
    ['longitude', '-180.1', 'Longitude must be between -180 and 180.'],
    ['offsetMinutes', '-1', 'Offset must be a whole number from 0 to 180.'],
    ['offsetMinutes', '181', 'Offset must be a whole number from 0 to 180.'],
    ['offsetMinutes', '1.5', 'Offset must be a whole number from 0 to 180.'],
    ['offsetMinutes', 'soon', 'Offset must be a whole number from 0 to 180.'],
    ['zone', 'Europe London', 'Enter a time zone such as Europe/London.'],
    ['zone', 'Europe\\London', 'Enter a time zone such as Europe/London.'],
  ])('rejects %s %j', (field, text, problem) => {
    expect(problemsFor(on({ [field]: text }))).toEqual({ [field]: problem });
  });

  it.each([
    ['latitude', '65'],
    ['latitude', '-65'],
    ['latitude', '0'],
    ['latitude', '+10.5'],
    ['latitude', '.5'],
    ['latitude', '10.'],
    ['latitude', '1e1'],
    ['latitude', ' 10.5 '],
    ['longitude', '180'],
    ['longitude', '-180'],
    ['offsetMinutes', '0'],
    ['offsetMinutes', '180'],
    ['offsetMinutes', ' 45 '],
    ['zone', 'Asia/Tokyo'],
    ['zone', 'America/Argentina/Buenos_Aires'],
    ['zone', 'Etc/GMT+1'],
    ['zone', ' UTC '],
  ])('accepts %s %j', (field, text) => {
    expect(problemsFor(on({ [field]: text }))).toEqual({});
  });

  it('reports every bad field at once', () => {
    expect(
      Object.keys(
        problemsFor(on({ latitude: '', longitude: 'x', offsetMinutes: '999', zone: ' a b' }))
      )
    ).toEqual(['latitude', 'longitude', 'offsetMinutes', 'zone']);
  });
});

describe('bodyFrom', () => {
  it('trims the text and keeps the switch', () => {
    expect(
      bodyFrom({
        enabled: true,
        latitude: ' 10.5 ',
        longitude: '-20.5\t',
        offsetMinutes: ' 30',
        zone: ' UTC ',
      })
    ).toEqual({
      enabled: true,
      latitude: '10.5',
      longitude: '-20.5',
      offsetMinutes: '30',
      zone: 'UTC',
    });
  });
});

describe('hasChanges', () => {
  const saved = on({ offsetMinutes: '30', zone: 'UTC' });

  it('is false for the same values, even with spaces around them', () => {
    expect(hasChanges({ ...saved }, saved)).toBe(false);
    expect(hasChanges({ ...saved, latitude: ' 10.5 ' }, saved)).toBe(false);
  });

  it.each([
    ['enabled', false],
    ['latitude', '11'],
    ['longitude', '21'],
    ['offsetMinutes', '31'],
    ['zone', 'Asia/Tokyo'],
  ])('is true when %s changes', (field, value) => {
    expect(hasChanges({ ...saved, [field]: value }, saved)).toBe(true);
  });
});

describe('keys and fields', () => {
  it('names the server setting for each form field, and back', () => {
    expect(KEYS).toEqual({
      latitude: 'daylight.latitude',
      longitude: 'daylight.longitude',
      offsetMinutes: 'daylight.offset-minutes',
      zone: 'daylight.zone',
    });
    expect(fieldOf('daylight.offset-minutes')).toBe('offsetMinutes');
    expect(fieldOf('daylight.zone')).toBe('zone');
    expect(fieldOf('daylight.enabled')).toBeUndefined();
    expect(fieldOf(undefined)).toBeUndefined();
  });
});

describe('stateText', () => {
  it('says On, Off, or Off because the problem', () => {
    expect(stateText({ state: 'on', problem: null })).toBe('On');
    expect(stateText({ state: 'off', problem: null })).toBe('Off');
    expect(stateText({ state: 'off', problem: 'daylight.latitude is required' })).toBe(
      'Off because daylight.latitude is required'
    );
    expect(stateText(undefined)).toBe('Off');
  });
});
