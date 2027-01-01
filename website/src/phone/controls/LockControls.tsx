import { mdiLock, mdiLockOpenVariant } from '@mdi/js';
import type { Lock } from '../home';
import type { Send } from '../Sheet';
import { CommandButton } from './CommandButton';

export function LockControls({ lock, send }: { lock: Lock; send: Send }) {
  return (
    <div className="row">
      <CommandButton
        icon={lock.locked ? mdiLockOpenVariant : mdiLock}
        label={lock.locked ? 'Unlock' : 'Lock'}
        onClick={() => send({ do: 'toggle' })}
      />
    </div>
  );
}
