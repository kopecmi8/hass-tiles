import {
  mdiGarage,
  mdiGarageOpen,
  mdiLightbulb,
  mdiLightbulbOff,
  mdiLock,
  mdiLockOpenVariant,
  mdiRobotVacuum,
  mdiStringLights,
  mdiThermostat,
  mdiValveClosed,
  mdiValveOpen,
} from '@mdi/js';
import type { Entity } from './home';

/** What a tile shows. Follows the app's widget/EntityPresenter.kt. */
export interface Look {
  icon: string;
  state: string;
  color: string;
  /** Whether the whole tile is tinted with the color, not just the icon. */
  active: boolean;
}

const GRAY = '#9e9e9e';

export function lookOf(entity: Entity): Look {
  switch (entity.type) {
    case 'light':
      return entity.on
        ? { icon: mdiLightbulb, state: `On · ${entity.brightness} %`, color: entity.color, active: true }
        : { icon: mdiLightbulbOff, state: 'Off', color: GRAY, active: false };
    case 'switch':
      return tinted(entity.on, '#2196f3', mdiStringLights, entity.on ? 'On' : 'Off');
    case 'thermostat':
      return tinted(
        entity.on,
        '#ff5722',
        mdiThermostat,
        `${heatingState(entity)} · ${degrees(entity.current)}`,
      );
    case 'lock':
      return entity.locked
        ? { icon: mdiLock, state: 'Locked', color: '#4caf50', active: false }
        : { icon: mdiLockOpenVariant, state: 'Unlocked', color: '#f44336', active: true };
    case 'garage': {
      const closed = entity.state === 'closed';
      return tinted(!closed, '#9c27b0', closed ? mdiGarage : mdiGarageOpen, capitalized(entity.state));
    }
    case 'valve': {
      const closed = entity.state === 'closed';
      const state = entity.state === 'open' ? `Open · ${entity.position} %` : capitalized(entity.state);
      return tinted(!closed, '#2196f3', closed ? mdiValveClosed : mdiValveOpen, state);
    }
    case 'vacuum':
      return tinted(entity.state !== 'docked', '#009688', mdiRobotVacuum, capitalized(entity.state));
  }
}

/** Whether a tap on the icon toggles it. Otherwise it opens the controls, like the rest of the tile. */
export function togglesOnTap(entity: Entity): boolean {
  return ['light', 'switch', 'garage', 'valve'].includes(entity.type);
}

export function heatingState(thermostat: { on: boolean; target: number; current: number }): string {
  if (!thermostat.on) return 'Off';
  return thermostat.target > thermostat.current ? 'Heating' : 'Idle';
}

export const degrees = (temperature: number) => `${temperature.toFixed(1)} °C`;

const tinted = (active: boolean, color: string, icon: string, state: string): Look => ({
  icon,
  state,
  color: active ? color : GRAY,
  active,
});

const capitalized = (text: string) => text[0]!.toUpperCase() + text.slice(1);
