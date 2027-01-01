/** The made-up home behind the phone on the page, and everything that can happen in it. */

export type Opening = 'open' | 'opening' | 'closed' | 'closing';

export interface Light {
  type: 'light';
  name: string;
  color: string;
  on: boolean;
  brightness: number;
}
export interface Switch {
  type: 'switch';
  name: string;
  on: boolean;
}
export interface Thermostat {
  type: 'thermostat';
  name: string;
  on: boolean;
  target: number;
  current: number;
}
export interface Lock {
  type: 'lock';
  name: string;
  locked: boolean;
}
export interface Garage {
  type: 'garage';
  name: string;
  state: Opening;
}
export interface Valve {
  type: 'valve';
  name: string;
  state: Opening;
  position: number;
}
export interface Vacuum {
  type: 'vacuum';
  name: string;
  state: 'cleaning' | 'paused' | 'returning' | 'docked';
}
export type Entity = Light | Switch | Thermostat | Lock | Garage | Valve | Vacuum;

export interface Home {
  outside: number;
  humidity: number;
  entities: Record<string, Entity>;
}

export const initialHome: Home = {
  outside: 4.3,
  humidity: 54,
  entities: {
    living: { type: 'light', name: 'Living room', color: '#ffb066', on: true, brightness: 80 },
    kitchen: { type: 'light', name: 'Kitchen', color: '#ffc107', on: true, brightness: 100 },
    office: { type: 'light', name: 'Office', color: '#4f70ff', on: true, brightness: 60 },
    bedroom: { type: 'light', name: 'Bedroom', color: '#ffc107', on: false, brightness: 40 },
    heating: { type: 'thermostat', name: 'Heating', on: true, target: 21.5, current: 20.5 },
    door: { type: 'lock', name: 'Front door', locked: true },
    garage: { type: 'garage', name: 'Garage door', state: 'closed' },
    garden: { type: 'valve', name: 'Back garden', state: 'open', position: 70 },
    vacuum: { type: 'vacuum', name: 'Vacuum', state: 'cleaning' },
    lights: { type: 'switch', name: 'Garden lights', on: true },
  },
};

export const MIN_TARGET = 7;
export const MAX_TARGET = 35;

export type Command =
  | { do: 'toggle' }
  | { do: 'setBrightness'; brightness: number }
  | { do: 'setColor'; color: string }
  | { do: 'setTarget'; target: number }
  | { do: 'open' }
  | { do: 'close' }
  | { do: 'stop' }
  | { do: 'startCleaning' }
  | { do: 'pauseCleaning' }
  | { do: 'returnToDock' }
  /** What is on its way (a door, the vacuum) got there. */
  | { do: 'arrive' };

export type HomeAction = { entity: string; command: Command } | { outside: number };

export function homeReducer(home: Home, action: HomeAction): Home {
  if ('outside' in action) return { ...home, outside: action.outside };
  const entity = home.entities[action.entity];
  if (!entity) return home;
  return { ...home, entities: { ...home.entities, [action.entity]: run(entity, action.command) } };
}

/** The entity after the command; the same one when it doesn't know the command. */
function run(entity: Entity, command: Command): Entity {
  switch (entity.type) {
    case 'light':
      if (command.do === 'toggle') return { ...entity, on: !entity.on };
      if (command.do === 'setBrightness') return { ...entity, on: true, brightness: command.brightness };
      if (command.do === 'setColor') return { ...entity, on: true, color: command.color };
      return entity;
    case 'switch':
      return command.do === 'toggle' ? { ...entity, on: !entity.on } : entity;
    case 'thermostat':
      if (command.do === 'toggle') return { ...entity, on: !entity.on };
      if (command.do === 'setTarget') return { ...entity, on: true, target: toHalfDegree(command.target) };
      return entity;
    case 'lock':
      return command.do === 'toggle' ? { ...entity, locked: !entity.locked } : entity;
    case 'garage':
      return { ...entity, state: nextOpening(entity.state, command) };
    case 'valve': {
      const state = nextOpening(entity.state, command);
      if (command.do === 'arrive' && state === 'open') return { ...entity, state, position: 100 };
      if (command.do === 'stop' && isMoving(entity)) return { ...entity, state, position: 50 };
      return { ...entity, state };
    }
    case 'vacuum':
      if (command.do === 'startCleaning') return { ...entity, state: 'cleaning' };
      if (command.do === 'pauseCleaning') return { ...entity, state: 'paused' };
      if (command.do === 'returnToDock') return { ...entity, state: 'returning' };
      if (command.do === 'arrive') return { ...entity, state: 'docked' };
      return entity;
  }
}

function nextOpening(state: Opening, command: Command): Opening {
  switch (command.do) {
    case 'toggle':
      return state === 'closed' || state === 'closing' ? 'opening' : 'closing';
    case 'open':
      return 'opening';
    case 'close':
      return state === 'closed' ? 'closed' : 'closing';
    case 'stop':
      return state === 'opening' || state === 'closing' ? 'open' : state;
    case 'arrive':
      return state === 'opening' ? 'open' : state === 'closing' ? 'closed' : state;
    default:
      return state;
  }
}

/** Whether it is on its way somewhere and will arrive by itself. */
export function isMoving(entity: Entity): boolean {
  return 'state' in entity && ['opening', 'closing', 'returning'].includes(entity.state);
}

/** What the home takes now, in watts: the lights and everything else. */
export function power(home: Home): number {
  const lights = Object.values(home.entities).filter(
    (entity) => entity.type === 'light' && entity.on,
  ) as Light[];
  return Math.round(388 + lights.reduce((sum, light) => sum + light.brightness / 10, 0));
}

function toHalfDegree(target: number): number {
  return Math.min(MAX_TARGET, Math.max(MIN_TARGET, Math.round(target * 2) / 2));
}
