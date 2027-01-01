import { mdiFire, mdiMinus, mdiPlus, mdiPower } from '@mdi/js';
import type { Thermostat } from '../home';
import { Icon } from '../Icon';
import type { Send } from '../Sheet';
import { Dial } from './Dial';

export function ThermostatControls({ thermostat, send }: { thermostat: Thermostat; send: Send }) {
  const { on, target } = thermostat;
  const setTarget = (value: number) => send({ do: 'setTarget', target: value });
  return (
    <>
      <Dial thermostat={thermostat} onChange={setTarget} />
      <div className="steps">
        <button aria-label="Lower" onClick={() => setTarget(target - 0.5)}>
          <Icon path={mdiMinus} />
        </button>
        <button aria-label="Higher" onClick={() => setTarget(target + 0.5)}>
          <Icon path={mdiPlus} />
        </button>
      </div>
      <div className="modes">
        <button aria-pressed={!on} onClick={() => on && send({ do: 'toggle' })}>
          <Icon path={mdiPower} />
          Off
        </button>
        <button aria-pressed={on} onClick={() => !on && send({ do: 'toggle' })}>
          <Icon path={mdiFire} />
          Heat
        </button>
      </div>
    </>
  );
}
