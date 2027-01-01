import { mdiArrowDown, mdiArrowUp, mdiStop, mdiValveClosed, mdiValveOpen } from '@mdi/js';
import { type Garage, isMoving, type Valve } from '../home';
import type { Send } from '../Sheet';
import { CommandButton } from './CommandButton';

/**
 * For what opens and closes: the garage door and the valve. As in the app, only the valve turns off
 * what it can't do now; the garage door doesn't tell how far it is open.
 */
export function OpeningControls({ entity, send }: { entity: Garage | Valve; send: Send }) {
  const valve = entity.type === 'valve';
  return (
    <div className="row">
      <CommandButton
        icon={valve ? mdiValveOpen : mdiArrowUp}
        label="Open"
        disabled={valve && entity.state === 'open' && entity.position === 100}
        onClick={() => send({ do: 'open' })}
      />
      <CommandButton
        icon={mdiStop}
        label="Stop"
        disabled={valve && !isMoving(entity)}
        onClick={() => send({ do: 'stop' })}
      />
      <CommandButton
        icon={valve ? mdiValveClosed : mdiArrowDown}
        label="Close"
        disabled={valve && entity.state === 'closed'}
        onClick={() => send({ do: 'close' })}
      />
    </div>
  );
}
