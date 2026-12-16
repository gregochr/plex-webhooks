import { useEffect, useRef, useState } from 'react';
import PropTypes from 'prop-types';
import { ApiError } from '../api/http';
import {
  DEFAULT_ZONE,
  KEYS,
  bodyFrom,
  draftFrom,
  fieldOf,
  hasChanges,
  problemsFor,
  stateText,
} from '../lib/daylight';

/** How often the report is re-read while the section is shown: the sun moves on, the page may stay open. */
export const REFRESH_MS = 60000;

const FIELDS = [
  { name: 'latitude', label: 'Latitude', unit: '°', mode: 'decimal' },
  { name: 'longitude', label: 'Longitude', unit: '°', mode: 'decimal' },
  { name: 'offsetMinutes', label: 'Offset', unit: 'min', mode: 'numeric' },
  { name: 'zone', label: 'Time zone', unit: '', mode: 'text' },
];

/** Where the gate stands today: the sun, the window the room counts as light, and whether it is light now. */
function Today({ daylight }) {
  if (daylight?.state !== 'on') {
    return null;
  }
  const sun = daylight.sun;
  if (!sun) {
    return (
      <p className="screen-note">
        Sunrise and sunset cannot be worked out here today, so the lights act as normal.
      </p>
    );
  }
  return (
    <>
      <p className="screen-note">
        Sunrise {sun.sunrise}, sunset {sun.sunset}. It counts as light from {sun.lightFrom} until{' '}
        {sun.lightUntil}.
      </p>
      <p className="daylight-now">{sun.daylightNow ? 'Daylight now' : 'Dark now'}</p>
    </>
  );
}

Today.propTypes = { daylight: PropTypes.object };

/**
 * The daylight gate's settings: a switch, latitude, longitude, an offset in minutes and a time zone, with the
 * gate's effective state and today's sun beneath. `daylight` is the config's block; `onSave` takes the request
 * body, returns once it is saved, and rejects with an ApiError otherwise. A 400 that names a field is shown
 * against that field.
 */
export default function DaylightSettings({ daylight, onSave, onRefresh }) {
  const [edits, setEdits] = useState({});
  const [serverErrors, setServerErrors] = useState({});
  const [message, setMessage] = useState(null);
  // While a save is in flight the form is locked, so there is never a second save and no edit that the
  // answer could discard.
  const [saving, setSaving] = useState(false);
  const inFlight = useRef(false);
  // The report goes stale as the day moves on, so re-read it every minute and when the tab is shown again.
  // Only the saved values come back; the draft (`edits`) is this component's own state and is never touched.
  const refresh = useRef(onRefresh);
  useEffect(() => {
    refresh.current = onRefresh;
  }, [onRefresh]);
  useEffect(() => {
    const run = () => refresh.current?.();
    const onVisible = () => {
      if (document.visibilityState === 'visible') {
        run();
      }
    };
    const timer = setInterval(run, REFRESH_MS);
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      clearInterval(timer);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, []);
  const saved = draftFrom(daylight);
  const draft = { ...saved, ...edits };
  const problems = problemsFor(draft);
  const errors = { ...problems, ...serverErrors };
  const canSave = !saving && hasChanges(draft, saved) && Object.keys(errors).length === 0;

  const edit = (name, value) => {
    setMessage(null);
    setEdits({ ...edits, [name]: value });
    // Switched off, the server no longer checks the range or the zone, so what it refused no longer applies.
    const kept = value === false ? [] : Object.entries(serverErrors).filter(([n]) => n !== name);
    setServerErrors(Object.fromEntries(kept));
  };

  const save = async (event) => {
    event.preventDefault();
    if (inFlight.current) {
      return;
    }
    inFlight.current = true;
    setSaving(true);
    try {
      await onSave(bodyFrom(draft));
      setEdits({});
      setMessage({ ok: true, text: 'Daylight settings saved.' });
    } catch (error) {
      const refused = error instanceof ApiError && error.status === 400;
      const name = refused ? fieldOf(error.body?.field) : undefined;
      if (name) {
        setServerErrors({ ...serverErrors, [name]: error.body.message });
      }
      setMessage({
        ok: false,
        text: name ? 'One setting was refused.' : 'The daylight settings were not saved.',
      });
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  };

  return (
    <form onSubmit={save} noValidate>
      <div className="toggle">
        <input
          id="daylight-enabled"
          type="checkbox"
          checked={draft.enabled}
          disabled={saving}
          onChange={(event) => edit('enabled', event.target.checked)}
        />
        <label htmlFor="daylight-enabled">
          <span className="toggle-label">Leave play and resume alone in daylight</span>
          <span className="toggle-hint">
            daylight.enabled: the lights only dim when it is dark.
          </span>
        </label>
      </div>
      <ul className="setting-list">
        {FIELDS.map(({ name, label, unit, mode }) => (
          <li key={name} className="setting">
            <div className="setting-name">
              <label htmlFor={`daylight-${name}`}>{label}</label>
              <span className="setting-key">{KEYS[name]}</span>
              {errors[name] && (
                <span id={`daylight-error-${name}`} className="setting-error">
                  {errors[name]}
                </span>
              )}
            </div>
            <input
              id={`daylight-${name}`}
              className={`input setting-input tnum${name === 'zone' ? ' setting-input-wide' : ''}`}
              inputMode={mode}
              value={draft[name]}
              disabled={saving}
              placeholder={name === 'zone' ? DEFAULT_ZONE : undefined}
              aria-invalid={Boolean(errors[name])}
              aria-describedby={errors[name] ? `daylight-error-${name}` : undefined}
              onChange={(event) => edit(name, event.target.value)}
            />
            {unit && <span className="setting-unit">{unit}</span>}
          </li>
        ))}
      </ul>
      <div className="setting-actions">
        <button
          type="button"
          className="btn btn-ghost"
          disabled={saving}
          onClick={() => {
            setEdits({});
            setServerErrors({});
            setMessage(null);
          }}
        >
          Discard
        </button>
        <button type="submit" className="btn btn-primary" disabled={!canSave}>
          Save daylight
        </button>
      </div>
      {message && (
        <p role="status" className={message.ok ? 'save-note' : 'save-note is-problem'}>
          {message.text}
        </p>
      )}
      <p className="daylight-state">Gate: {stateText(daylight)}</p>
      <Today daylight={daylight} />
    </form>
  );
}

DaylightSettings.propTypes = {
  daylight: PropTypes.object,
  onSave: PropTypes.func.isRequired,
  onRefresh: PropTypes.func,
};
