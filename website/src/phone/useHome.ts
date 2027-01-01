import { useEffect, useReducer, useRef } from 'react';
import { type Entity, homeReducer, initialHome, isMoving } from './home';

const MOVE_MS = 2200; // how long a door, the valve or the vacuum's way home takes

/** The home's state, and what changes it. What starts moving arrives by itself after a while. */
export function useHome() {
  const [home, change] = useReducer(homeReducer, initialHome);
  const timers = useRef(new Map<string, { state: string; timer: number }>());

  useEffect(() => {
    for (const [id, entity] of Object.entries(home.entities)) {
      const state = movement(entity);
      const running = timers.current.get(id);
      if (running?.state === state) continue;
      // It started, stopped or turned around.
      clearTimeout(running?.timer);
      timers.current.delete(id);
      if (!state) continue;
      const timer = window.setTimeout(() => change({ entity: id, command: { do: 'arrive' } }), MOVE_MS);
      timers.current.set(id, { state, timer });
    }
  }, [home.entities]);

  return [home, change] as const;
}

const movement = (entity: Entity) => (isMoving(entity) && 'state' in entity ? entity.state : undefined);
