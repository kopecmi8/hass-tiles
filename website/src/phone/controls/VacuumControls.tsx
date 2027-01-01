import { mdiHomeImportOutline, mdiPause, mdiPlay } from '@mdi/js';
import type { Vacuum } from '../home';
import type { Send } from '../Sheet';
import { CommandButton } from './CommandButton';

export function VacuumControls({ vacuum, send }: { vacuum: Vacuum; send: Send }) {
  return (
    <div className="row">
      {vacuum.state === 'cleaning' ? (
        <CommandButton icon={mdiPause} label="Pause" onClick={() => send({ do: 'pauseCleaning' })} />
      ) : (
        <CommandButton icon={mdiPlay} label="Start" onClick={() => send({ do: 'startCleaning' })} />
      )}
      <CommandButton
        icon={mdiHomeImportOutline}
        label="Return home"
        disabled={vacuum.state === 'returning' || vacuum.state === 'docked'}
        onClick={() => send({ do: 'returnToDock' })}
      />
    </div>
  );
}
