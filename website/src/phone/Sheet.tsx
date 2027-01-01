import { type ReactNode, useEffect, useRef } from 'react';
import { withColor } from './color';
import { LightControls } from './controls/LightControls';
import { LockControls } from './controls/LockControls';
import { OpeningControls } from './controls/OpeningControls';
import { ThermostatControls } from './controls/ThermostatControls';
import { VacuumControls } from './controls/VacuumControls';
import type { Command, Entity } from './home';
import { Icon } from './Icon';
import { lookOf } from './look';

export type Send = (command: Command) => void;

interface SheetProps {
  entity: Entity;
  send: Send;
  onClose: () => void;
}

/** The controls that slide over the home screen after a tap on a tile. */
export function Sheet({ entity, send, onClose }: SheetProps) {
  const sheet = useRef<HTMLDivElement>(null);
  useEffect(() => sheet.current?.focus({ preventScroll: true }), []);

  const look = lookOf(entity);
  return (
    <div
      ref={sheet}
      className="sheet"
      role="dialog"
      aria-label={entity.name}
      tabIndex={-1}
      style={withColor(look.color)}
      onKeyDown={(event) => event.key === 'Escape' && onClose()}
    >
      <button className="grip" aria-label="Close controls" onClick={onClose} />
      <div className="head">
        <i>
          <Icon path={look.icon} />
        </i>
        <div>
          <b>{entity.name}</b>
          <span>{look.state}</span>
        </div>
        {(entity.type === 'light' || entity.type === 'switch') && (
          <button
            className="switch"
            role="switch"
            aria-checked={entity.on}
            aria-label={entity.name}
            onClick={() => send({ do: 'toggle' })}
          />
        )}
      </div>
      {controlsFor(entity, send)}
    </div>
  );
}

function controlsFor(entity: Entity, send: Send): ReactNode {
  switch (entity.type) {
    case 'light':
      return <LightControls light={entity} send={send} />;
    case 'thermostat':
      return <ThermostatControls thermostat={entity} send={send} />;
    case 'lock':
      return <LockControls lock={entity} send={send} />;
    case 'garage':
    case 'valve':
      return <OpeningControls entity={entity} send={send} />;
    case 'vacuum':
      return <VacuumControls vacuum={entity} send={send} />;
    case 'switch':
      return null; // its switch is in the heading
  }
}
