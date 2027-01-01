import { mdiArrowDown, mdiArrowUp, mdiStop, mdiValveClosed, mdiValveOpen } from '@mdi/js';
import { type Garage, isMoving, type Valve } from '../home';
import type { Send } from '../Sheet';
import { CommandButton } from './CommandButton';

/** For what opens and closes: the garage door and the valve. */
export function OpeningControls({ entity, send }: { entity: Garage | Valve; send: Send }) {
  const valve = entity.type === 'valve';
  const fullyOpen = entity.state === 'open' && (!valve || entity.position === 100);
  return (
    <div className="row">
      <CommandButton
        icon={valve ? mdiValveOpen : mdiArrowUp}
        label="Open"
        disabled={fullyOpen}
        onClick={() => send({ do: 'open' })}
      />
      <CommandButton
        icon={mdiStop}
        label="Stop"
        disabled={!isMoving(entity)}
        onClick={() => send({ do: 'stop' })}
      />
      <CommandButton
        icon={valve ? mdiValveClosed : mdiArrowDown}
        label="Close"
        disabled={entity.state === 'closed'}
        onClick={() => send({ do: 'close' })}
      />
    </div>
  );
}
