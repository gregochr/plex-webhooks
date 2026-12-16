import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ApiError } from '../api/http';
import { daylightOff, daylightOn } from '../test/fixtures';
import DaylightSettings from './DaylightSettings';

function setup(daylight = daylightOff, onSave = vi.fn().mockResolvedValue({})) {
  const user = userEvent.setup();
  const view = render(<DaylightSettings daylight={daylight} onSave={onSave} />);
  return { user, onSave, ...view };
}

const save = () => screen.getByRole('button', { name: 'Save daylight' });
const type = async (user, label, text) => {
  const input = screen.getByLabelText(label);
  await user.clear(input);
  if (text) {
    await user.type(input, text);
  }
};

describe('DaylightSettings', () => {
  it('gives each field its units, keyboard mode and width', () => {
    setup();
    const lat = screen.getByLabelText('Latitude');
    expect(lat).toHaveAttribute('inputmode', 'decimal');
    expect(screen.getByLabelText('Longitude')).toHaveAttribute('inputmode', 'decimal');
    expect(screen.getByLabelText('Offset')).toHaveAttribute('inputmode', 'numeric');
    expect(screen.getByLabelText('Time zone')).toHaveAttribute('inputmode', 'text');
    expect(screen.getAllByText('°')).toHaveLength(2);
    expect(screen.getByText('min')).toBeInTheDocument();
    expect(screen.getByLabelText('Time zone')).toHaveClass('setting-input-wide');
    expect(lat).not.toHaveClass('setting-input-wide');
    expect(lat).not.toHaveAttribute('placeholder');
    expect(
      screen.getByLabelText('Time zone').closest('li').querySelectorAll('.setting-unit')
    ).toHaveLength(0);
  });

  it('shows the saved values, with the gate off and nothing to save', () => {
    setup();
    expect(
      screen.getByRole('checkbox', { name: /Leave play and resume alone in daylight/ })
    ).not.toBeChecked();
    expect(screen.getByLabelText('Latitude')).toHaveValue('');
    expect(screen.getByLabelText('Time zone')).toHaveAttribute('placeholder', 'Europe/London');
    expect(screen.getByText('Gate: Off')).toBeInTheDocument();
    expect(save()).toBeDisabled();
    expect(screen.queryByText('Daylight now')).not.toBeInTheDocument();
    expect(screen.queryByText(/Sunrise/)).not.toBeInTheDocument();
  });

  it("shows a saved gate: values, state, today's sun and the light window", () => {
    setup(daylightOn);
    expect(screen.getByRole('checkbox', { name: /Leave play and resume/ })).toBeChecked();
    expect(screen.getByLabelText('Latitude')).toHaveValue('10.5');
    expect(screen.getByLabelText('Longitude')).toHaveValue('-20.5');
    expect(screen.getByLabelText('Offset')).toHaveValue('30');
    expect(screen.getByLabelText('Time zone')).toHaveValue('Asia/Tokyo');
    expect(screen.getByText('Gate: On')).toBeInTheDocument();
    expect(
      screen.getByText('Sunrise 06:30, sunset 18:10. It counts as light from 07:00 until 17:40.')
    ).toBeInTheDocument();
    expect(screen.getByText('Daylight now')).toBeInTheDocument();
  });

  it('says dark now when the gate does', () => {
    setup({ ...daylightOn, sun: { ...daylightOn.sun, daylightNow: false } });
    expect(screen.getByText('Dark now')).toBeInTheDocument();
    expect(screen.queryByText('Daylight now')).not.toBeInTheDocument();
  });

  it('says the lights act as normal when the sun cannot be worked out', () => {
    setup({ ...daylightOn, sun: null });
    expect(screen.getByText('Gate: On')).toBeInTheDocument();
    expect(screen.getByText(/cannot be worked out here today/)).toBeInTheDocument();
    expect(screen.queryByText(/Daylight now|Dark now/)).not.toBeInTheDocument();
  });

  it('says the gate is off because of the problem, and shows no sun', () => {
    setup({
      ...daylightOn,
      latitude: '99',
      state: 'off',
      problem: 'daylight.latitude must be between -65.0 and 65.0',
      sun: null,
    });
    expect(
      screen.getByText('Gate: Off because daylight.latitude must be between -65.0 and 65.0')
    ).toBeInTheDocument();
    expect(screen.queryByText(/Sunrise/)).not.toBeInTheDocument();
  });

  it('switching on with nothing typed says what is missing, inline, and keeps Save off', async () => {
    const { user } = setup();
    await user.click(screen.getByRole('checkbox', { name: /Leave play and resume/ }));

    expect(screen.getByText('Latitude is required.')).toBeInTheDocument();
    expect(screen.getByText('Longitude is required.')).toBeInTheDocument();
    expect(screen.getByLabelText('Latitude')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Latitude')).toHaveAccessibleDescription(/Latitude is required/);
    expect(screen.getByLabelText('Offset')).toHaveAttribute('aria-invalid', 'false');
    expect(screen.getByLabelText('Offset')).not.toHaveAttribute('aria-describedby');
    expect(save()).toBeDisabled();
  });

  it('enables Save once on with good coordinates, and sends the trimmed body', async () => {
    const { user, onSave } = setup();
    await user.click(screen.getByRole('checkbox', { name: /Leave play and resume/ }));
    await type(user, 'Latitude', ' 10.5 ');
    await type(user, 'Longitude', '-20.5');
    expect(save()).toBeEnabled();

    await user.click(save());

    expect(onSave).toHaveBeenCalledTimes(1);
    expect(onSave).toHaveBeenCalledWith({
      enabled: true,
      latitude: '10.5',
      longitude: '-20.5',
      offsetMinutes: '',
      zone: '',
    });
    expect(await screen.findByText('Daylight settings saved.')).toBeInTheDocument();
  });

  it('saves switching off with the coordinates blank', async () => {
    const { user, onSave } = setup(daylightOn);
    await user.click(screen.getByRole('checkbox', { name: /Leave play and resume/ }));
    expect(save()).toBeEnabled();

    await user.click(save());

    expect(onSave).toHaveBeenCalledWith({
      enabled: false,
      latitude: '10.5',
      longitude: '-20.5',
      offsetMinutes: '30',
      zone: 'Asia/Tokyo',
    });
  });

  it.each([
    ['Latitude', '70', 'Latitude must be between -65 and 65.'],
    ['Longitude', 'east', 'Longitude must be a number.'],
    ['Offset', '200', 'Offset must be a whole number from 0 to 180.'],
    ['Time zone', 'Europe London', 'Enter a time zone such as Europe/London.'],
  ])('shows %s problems inline and keeps Save off', async (label, text, problem) => {
    const { user } = setup(daylightOn);
    await type(user, label, text);

    expect(screen.getByText(problem)).toBeInTheDocument();
    expect(screen.getByLabelText(label)).toHaveAttribute('aria-invalid', 'true');
    expect(save()).toBeDisabled();

    await user.click(screen.getByRole('button', { name: 'Discard' }));
    expect(screen.queryByText(problem)).not.toBeInTheDocument();
  });

  it('keeps Save off when nothing differs, even after typing the saved value back', async () => {
    const { user } = setup(daylightOn);
    await type(user, 'Latitude', '11');
    expect(save()).toBeEnabled();

    await type(user, 'Latitude', '10.5');

    expect(save()).toBeDisabled();
  });

  it('Discard puts the saved values back and clears the message', async () => {
    const { user } = setup(daylightOn);
    await type(user, 'Latitude', '11');
    await user.click(save());
    expect(await screen.findByText('Daylight settings saved.')).toBeInTheDocument();
    await type(user, 'Longitude', '5');

    await user.click(screen.getByRole('button', { name: 'Discard' }));

    expect(screen.getByLabelText('Longitude')).toHaveValue('-20.5');
    expect(screen.queryByText('Daylight settings saved.')).not.toBeInTheDocument();
  });

  it("shows the server's answer against the field it names, then clears it when that field is edited", async () => {
    const refusal = new ApiError(400, {
      field: 'daylight.zone',
      message: 'daylight.zone is not a time zone',
    });
    const { user, onSave } = setup(daylightOn, vi.fn().mockRejectedValue(refusal));
    await type(user, 'Time zone', 'Mars/Olympus');
    await user.click(save());

    expect(await screen.findByText('daylight.zone is not a time zone')).toBeInTheDocument();
    expect(screen.getByText('One setting was refused.')).toBeInTheDocument();
    expect(screen.getByLabelText('Time zone')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Latitude')).toHaveAttribute('aria-invalid', 'false');
    expect(save()).toBeDisabled();
    expect(onSave).toHaveBeenCalledTimes(1);

    await type(user, 'Time zone', 'Asia/Seoul');

    expect(screen.queryByText('daylight.zone is not a time zone')).not.toBeInTheDocument();
    expect(screen.queryByText('One setting was refused.')).not.toBeInTheDocument();
    expect(save()).toBeEnabled();
  });

  it("keeps another field's server error when a different field is edited", async () => {
    const refusal = new ApiError(400, {
      field: 'daylight.zone',
      message: 'daylight.zone is not a time zone',
    });
    const { user } = setup(daylightOn, vi.fn().mockRejectedValue(refusal));
    await type(user, 'Time zone', 'Mars/Olympus');
    await user.click(save());
    await screen.findByText('daylight.zone is not a time zone');

    await type(user, 'Offset', '15');

    expect(screen.getByText('daylight.zone is not a time zone')).toBeInTheDocument();
  });

  it.each([
    [
      'a 400 naming a setting the form has no field for',
      new ApiError(400, { field: 'daylight.enabled', message: 'x' }),
    ],
    ['a 400 with no body', new ApiError(400)],
    ['a server error', new ApiError(500, { field: 'daylight.zone', message: 'x' })],
    ['a cancelled sign-in', new Error('cancelled')],
  ])('says it was not saved after %s, and keeps what was typed', async (_, failure) => {
    const { user } = setup(daylightOn, vi.fn().mockRejectedValue(failure));
    await type(user, 'Latitude', '11');
    await user.click(save());

    expect(await screen.findByText('The daylight settings were not saved.')).toBeInTheDocument();
    expect(screen.getByLabelText('Latitude')).toHaveValue('11');
    expect(save()).toBeEnabled();
    expect(screen.queryByText('x')).not.toBeInTheDocument();
  });

  it('styles a success as a note and a failure as a problem', async () => {
    const { user } = setup(daylightOn);
    await type(user, 'Latitude', '11');
    await user.click(save());
    expect(await screen.findByRole('status')).toHaveClass('save-note');
    expect(screen.getByRole('status')).not.toHaveClass('is-problem');
  });

  it('styles a failed save as a problem', async () => {
    const { user } = setup(daylightOn, vi.fn().mockRejectedValue(new Error('no')));
    await type(user, 'Latitude', '11');
    await user.click(save());
    expect(await screen.findByRole('status')).toHaveClass('is-problem');
  });

  it('Discard also clears a refusal and its message', async () => {
    const refusal = new ApiError(400, { field: 'daylight.zone', message: 'zone refused' });
    const { user } = setup(daylightOn, vi.fn().mockRejectedValue(refusal));
    await type(user, 'Time zone', 'Mars/Olympus');
    await user.click(save());
    await screen.findByText('zone refused');

    await user.click(screen.getByRole('button', { name: 'Discard' }));

    expect(screen.queryByText('zone refused')).not.toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Time zone')).toHaveValue('Asia/Tokyo');
  });

  it('switching the gate off drops what the server refused, so Save works again', async () => {
    const refusal = new ApiError(400, {
      field: 'daylight.zone',
      message: 'daylight.zone is not a time zone',
    });
    const onSave = vi.fn().mockRejectedValueOnce(refusal).mockResolvedValue({});
    const { user } = setup(daylightOn, onSave);
    await type(user, 'Time zone', 'Mars/Olympus');
    await user.click(save());
    await screen.findByText('daylight.zone is not a time zone');
    expect(save()).toBeDisabled();

    await user.click(screen.getByRole('checkbox', { name: /Leave play and resume/ }));

    expect(screen.queryByText('daylight.zone is not a time zone')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Time zone')).toHaveAttribute('aria-invalid', 'false');
    expect(save()).toBeEnabled();
    await user.click(save());
    expect(onSave).toHaveBeenCalledTimes(2);
    expect(onSave).toHaveBeenLastCalledWith(
      expect.objectContaining({ enabled: false, zone: 'Mars/Olympus' })
    );
    expect(await screen.findByText('Daylight settings saved.')).toBeInTheDocument();
  });

  it('editing another field keeps a refusal, but switching off clears them all', async () => {
    const refusal = new ApiError(400, { field: 'daylight.zone', message: 'zone refused' });
    const { user } = setup(daylightOn, vi.fn().mockRejectedValue(refusal));
    await type(user, 'Time zone', 'Mars/Olympus');
    await user.click(save());
    await screen.findByText('zone refused');

    await type(user, 'Offset', '15');
    expect(screen.getByText('zone refused')).toBeInTheDocument();
    await user.click(screen.getByRole('checkbox', { name: /Leave play and resume/ }));

    expect(screen.queryByText('zone refused')).not.toBeInTheDocument();
  });

  it('switching the gate back on does not clear a refusal', async () => {
    const refusal = new ApiError(400, { field: 'daylight.zone', message: 'zone refused' });
    const { user } = setup({ ...daylightOn, enabled: false }, vi.fn().mockRejectedValue(refusal));
    await type(user, 'Time zone', 'Mars/Olympus');
    await user.click(save());
    await screen.findByText('zone refused');

    await user.click(screen.getByRole('checkbox', { name: /Leave play and resume/ }));

    expect(screen.getByText('zone refused')).toBeInTheDocument();
  });

  it('locks the form while a save is in flight: no edit, no second save, and nothing is discarded', async () => {
    let finish;
    const onSave = vi.fn(
      () =>
        new Promise((resolve) => {
          finish = resolve;
        })
    );
    const { user } = setup(daylightOn, onSave);
    await type(user, 'Latitude', '11');
    await user.click(save());

    expect(save()).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Discard' })).toBeDisabled();
    expect(screen.getByRole('checkbox', { name: /Leave play and resume/ })).toBeDisabled();
    ['Latitude', 'Longitude', 'Offset', 'Time zone'].forEach((label) =>
      expect(screen.getByLabelText(label)).toBeDisabled()
    );
    await user.type(screen.getByLabelText('Longitude'), '9');
    expect(screen.getByLabelText('Longitude')).toHaveValue('-20.5');
    const form = screen.getByLabelText('Latitude').closest('form');
    fireEvent.submit(form);
    fireEvent.submit(form);
    expect(onSave).toHaveBeenCalledTimes(1);

    await act(async () => finish({}));

    expect(await screen.findByText('Daylight settings saved.')).toBeInTheDocument();
    expect(screen.getByLabelText('Latitude')).toBeEnabled();
    expect(save()).toBeDisabled();
  });

  it('unlocks after a failed save too, keeping what was typed, and can save again', async () => {
    const onSave = vi.fn().mockRejectedValueOnce(new Error('no')).mockResolvedValue({});
    const { user } = setup(daylightOn, onSave);
    await type(user, 'Latitude', '11');
    await user.click(save());
    await screen.findByText('The daylight settings were not saved.');

    expect(screen.getByLabelText('Latitude')).toBeEnabled();
    expect(screen.getByLabelText('Latitude')).toHaveValue('11');
    await user.click(save());

    expect(onSave).toHaveBeenCalledTimes(2);
    expect(await screen.findByText('Daylight settings saved.')).toBeInTheDocument();
  });

  it('submits without a page navigation', async () => {
    const { user } = setup(daylightOn);
    await type(user, 'Latitude', '11');
    const form = screen.getByLabelText('Latitude').closest('form');
    const submitted = fireEvent.submit(form);
    expect(submitted).toBe(false);
    await user.click(screen.getByRole('button', { name: 'Discard' }));
  });

  it('does not count spaces around a saved value as a change', () => {
    setup({ ...daylightOn, latitude: ' 10.5 ' });
    expect(save()).toBeDisabled();
  });

  it('follows a saved block that arrives or changes, until something is typed', () => {
    const onSave = vi.fn();
    const { rerender } = render(<DaylightSettings daylight={undefined} onSave={onSave} />);
    expect(screen.getByLabelText('Latitude')).toHaveValue('');

    rerender(<DaylightSettings daylight={daylightOn} onSave={onSave} />);

    expect(screen.getByLabelText('Latitude')).toHaveValue('10.5');
    expect(screen.getByText('Gate: On')).toBeInTheDocument();
  });
});

describe('DaylightSettings keeps the report fresh', () => {
  const dark = { ...daylightOn, sun: { ...daylightOn.sun, daylightNow: false } };
  const later = {
    ...daylightOn,
    sun: {
      sunrise: '06:31',
      sunset: '18:08',
      lightFrom: '07:01',
      lightUntil: '17:38',
      daylightNow: true,
    },
  };

  const mount = (daylight, onRefresh = vi.fn()) => {
    const view = render(
      <DaylightSettings daylight={daylight} onSave={vi.fn()} onRefresh={onRefresh} />
    );
    return { onRefresh, ...view };
  };

  afterEach(() => {
    vi.useRealTimers();
  });

  it('asks for the report once a minute, and not before', () => {
    vi.useFakeTimers();
    const { onRefresh } = mount(daylightOn);

    vi.advanceTimersByTime(59999);
    expect(onRefresh).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(onRefresh).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(60000);
    expect(onRefresh).toHaveBeenCalledTimes(2);
  });

  it('shows the report it is given: dark now, then daylight now with new sun times', () => {
    const { rerender } = mount(dark);
    expect(screen.getByText('Dark now')).toBeInTheDocument();

    rerender(<DaylightSettings daylight={later} onSave={vi.fn()} onRefresh={vi.fn()} />);

    expect(screen.getByText('Daylight now')).toBeInTheDocument();
    expect(screen.getByText(/Sunrise 06:31, sunset 18:08/)).toBeInTheDocument();
  });

  it('keeps a draft being edited when the report is refreshed', () => {
    const { rerender } = mount(dark);
    fireEvent.change(screen.getByLabelText('Latitude'), { target: { value: '12.5' } });
    fireEvent.click(screen.getByRole('checkbox', { name: /Leave play and resume/ }));

    rerender(<DaylightSettings daylight={later} onSave={vi.fn()} onRefresh={vi.fn()} />);

    expect(screen.getByLabelText('Latitude')).toHaveValue('12.5');
    expect(screen.getByRole('checkbox', { name: /Leave play and resume/ })).not.toBeChecked();
    expect(screen.getByText('Daylight now')).toBeInTheDocument();
    expect(save()).toBeEnabled();
  });

  it('asks again when the page becomes visible, but not when it is hidden', () => {
    const { onRefresh } = mount(daylightOn);
    const visibility = vi.spyOn(document, 'visibilityState', 'get');

    visibility.mockReturnValue('hidden');
    document.dispatchEvent(new Event('visibilitychange'));
    expect(onRefresh).not.toHaveBeenCalled();
    visibility.mockReturnValue('visible');
    document.dispatchEvent(new Event('visibilitychange'));
    expect(onRefresh).toHaveBeenCalledTimes(1);
    visibility.mockRestore();
  });

  it('stops the timer and the listener when it unmounts', () => {
    vi.useFakeTimers();
    const { onRefresh, unmount } = mount(daylightOn);
    expect(vi.getTimerCount()).toBe(1);

    unmount();

    expect(vi.getTimerCount()).toBe(0);
    vi.advanceTimersByTime(180000);
    document.dispatchEvent(new Event('visibilitychange'));
    expect(onRefresh).not.toHaveBeenCalled();
  });

  it('calls the latest onRefresh, without restarting the timer', () => {
    vi.useFakeTimers();
    const first = vi.fn();
    const second = vi.fn();
    const { rerender } = mount(daylightOn, first);
    vi.advanceTimersByTime(30000);

    rerender(<DaylightSettings daylight={daylightOn} onSave={vi.fn()} onRefresh={second} />);
    vi.advanceTimersByTime(30000);

    expect(first).not.toHaveBeenCalled();
    expect(second).toHaveBeenCalledTimes(1);
  });

  it('copes with no onRefresh', () => {
    vi.useFakeTimers();
    render(<DaylightSettings daylight={daylightOn} onSave={vi.fn()} />);

    expect(() => vi.advanceTimersByTime(60000)).not.toThrow();
  });
});
