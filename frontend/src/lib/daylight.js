// The daylight gate's settings on the Config screen. The checks mirror the server's (DaylightRules). Whether the
// gate is on or off, a value may only be made of the characters its setting needs (a decimal number, digits, a zone
// id of letters, digits and / _ + -, at most 64 long): nothing else is ever saved. Only when it is on are a
// latitude within ±65 and a longitude within ±180 required, the offset (optional) within 0 to 180 whole minutes,
// and the zone (optional, blank means Europe/London) checked. The server stays the authority on whether a zone
// exists, and its answer is shown against the field too.

export const MAX_LATITUDE = 65;
export const MAX_LONGITUDE = 180;
export const MAX_OFFSET_MINUTES = 180;
export const MAX_ZONE_LENGTH = 64;
export const DEFAULT_ZONE = 'Europe/London';

/** The server's setting keys, by form field. */
export const KEYS = {
  latitude: 'daylight.latitude',
  longitude: 'daylight.longitude',
  offsetMinutes: 'daylight.offset-minutes',
  zone: 'daylight.zone',
};

/** The form field for a server setting key, or undefined for a key the form has no field for. */
export const fieldOf = (key) => Object.keys(KEYS).find((name) => KEYS[name] === key);

const DECIMAL = /^[+-]?(\d+\.?\d*|\.\d+)$/;
const DIGITS = /^\d+$/;
const ZONE = /^[A-Za-z0-9/_+-]+$/;

/** The form's values for a saved `daylight` block (the config's), with text for every field. */
export function draftFrom(daylight) {
  return {
    enabled: daylight?.enabled === true,
    latitude: daylight?.latitude ?? '',
    longitude: daylight?.longitude ?? '',
    offsetMinutes: daylight?.offsetMinutes ?? '',
    zone: daylight?.zone ?? '',
  };
}

function coordinateProblem(text, label, limit, enabled) {
  const value = text.trim();
  if (value === '') {
    return enabled ? `${label} is required.` : null;
  }
  if (!DECIMAL.test(value)) {
    return `${label} must be a number.`;
  }
  return enabled && Math.abs(Number(value)) > limit
    ? `${label} must be between -${limit} and ${limit}.`
    : null;
}

function offsetProblem(text, enabled) {
  const value = text.trim();
  if (value === '') {
    return null;
  }
  return DIGITS.test(value) && (!enabled || Number(value) <= MAX_OFFSET_MINUTES)
    ? null
    : `Offset must be a whole number from 0 to ${MAX_OFFSET_MINUTES}.`;
}

function zoneProblem(text) {
  const value = text.trim();
  return value === '' || (value.length <= MAX_ZONE_LENGTH && ZONE.test(value))
    ? null
    : 'Enter a time zone such as Europe/London.';
}

/**
 * The problems a draft would meet on the server, by field. A value that is not made of the right characters is a
 * problem on or off; a missing or out-of-range one only when the gate is on.
 */
export function problemsFor(draft) {
  const { enabled } = draft;
  const found = {
    latitude: coordinateProblem(draft.latitude, 'Latitude', MAX_LATITUDE, enabled),
    longitude: coordinateProblem(draft.longitude, 'Longitude', MAX_LONGITUDE, enabled),
    offsetMinutes: offsetProblem(draft.offsetMinutes, enabled),
    zone: zoneProblem(draft.zone),
  };
  return Object.fromEntries(Object.entries(found).filter(([, problem]) => problem !== null));
}

/** The request body for a draft: the switch, and each value as trimmed text. */
export function bodyFrom(draft) {
  return {
    enabled: draft.enabled,
    latitude: draft.latitude.trim(),
    longitude: draft.longitude.trim(),
    offsetMinutes: draft.offsetMinutes.trim(),
    zone: draft.zone.trim(),
  };
}

/** True when a draft differs from the saved one in the switch or in any value (ignoring spaces around it). */
export function hasChanges(draft, saved) {
  return (
    draft.enabled !== saved.enabled ||
    ['latitude', 'longitude', 'offsetMinutes', 'zone'].some(
      (name) => draft[name].trim() !== saved[name].trim()
    )
  );
}

/** What the gate is doing: On, Off, or Off because the server's problem (which names the setting, never the value). */
export function stateText(daylight) {
  if (daylight?.state === 'on') {
    return 'On';
  }
  return daylight?.problem ? `Off because ${daylight.problem}` : 'Off';
}
