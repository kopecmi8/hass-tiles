import { mdiThermometer } from '@mdi/js';
import type { PointerEvent } from 'react';
import { MAX_TARGET, MIN_TARGET, type Thermostat } from '../home';
import { Icon } from '../Icon';
import { degrees, heatingState } from '../look';

// The arc runs clockwise from the bottom left over the top to the bottom right.
const ARC = 'M36.4 163.6A90 90 0 1 1 163.6 163.6';
const ARC_START = 135; // degrees clockwise from the right
const ARC_LENGTH = 270;

// In widths of the dial. A touch further from the ring, as on the number in the middle, does nothing.
const RADIUS = 0.45;
const REACH = 0.16;

/** The thermostat's dial. It follows a finger; the buttons below it do the same for a keyboard. */
export function Dial({
  thermostat,
  onChange,
}: {
  thermostat: Thermostat;
  onChange: (target: number) => void;
}) {
  const follow = (event: PointerEvent<HTMLDivElement>) => onChange(temperatureAt(event));
  const [whole, tenth] = thermostat.target.toFixed(1).split('.');
  const filled = ((thermostat.target - MIN_TARGET) / (MAX_TARGET - MIN_TARGET)) * 100;

  return (
    <div
      className="dial"
      onPointerDown={(event) => {
        if (!isOnRing(event)) return;
        event.currentTarget.setPointerCapture(event.pointerId);
        follow(event);
      }}
      onPointerMove={(event) => event.currentTarget.hasPointerCapture(event.pointerId) && follow(event)}
    >
      <svg viewBox="0 0 200 200" aria-hidden="true">
        <path className="track" d={ARC} />
        {thermostat.on && (
          <path className="value" d={ARC} pathLength={100} strokeDasharray={`${filled} 200`} />
        )}
      </svg>
      <div>
        <em>{heatingState(thermostat)}</em>
        <strong>
          {whole}
          <small>.{tenth}°C</small>
        </strong>
        <em>
          <Icon path={mdiThermometer} />
          {degrees(thermostat.current)}
        </em>
      </div>
    </div>
  );
}

/** Where the pointer is from the dial's middle, in widths of the dial. */
function fromMiddle(event: PointerEvent<HTMLDivElement>) {
  const box = event.currentTarget.getBoundingClientRect();
  return {
    x: (event.clientX - box.left) / box.width - 0.5,
    y: (event.clientY - box.top) / box.height - 0.5,
  };
}

function isOnRing(event: PointerEvent<HTMLDivElement>): boolean {
  const { x, y } = fromMiddle(event);
  return Math.abs(Math.hypot(x, y) - RADIUS) <= REACH;
}

function temperatureAt(event: PointerEvent<HTMLDivElement>): number {
  const { x, y } = fromMiddle(event);
  const angle = (Math.atan2(y, x) * 180) / Math.PI;
  const alongArc = (angle - ARC_START + 360) % 360;
  // In the gap at the bottom, the nearer end counts.
  const middleOfGap = ARC_LENGTH + (360 - ARC_LENGTH) / 2;
  const share = alongArc > middleOfGap ? 0 : Math.min(alongArc / ARC_LENGTH, 1);
  return MIN_TARGET + share * (MAX_TARGET - MIN_TARGET);
}
