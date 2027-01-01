import type { CSSProperties } from 'react';
import type { Light } from '../home';
import type { Send } from '../Sheet';

const COLORS = {
  Red: '#ff3b30',
  Orange: '#ff9500',
  Yellow: '#ffcc00',
  Green: '#34c759',
  Turquoise: '#00c7be',
  Blue: '#007aff',
  Purple: '#af52de',
  Pink: '#ff2d55',
};

export function LightControls({ light, send }: { light: Light; send: Send }) {
  const brightness = light.on ? light.brightness : 1;
  return (
    <>
      <label>
        Brightness
        <output>{brightness} %</output>
        <input
          type="range"
          min={1}
          max={100}
          value={brightness}
          style={{ '--filled': `${brightness}%` } as CSSProperties}
          onChange={(event) => send({ do: 'setBrightness', brightness: event.target.valueAsNumber })}
        />
      </label>
      <p>Color</p>
      <div className="colors">
        {Object.entries(COLORS).map(([name, color]) => (
          <button
            key={name}
            aria-label={name}
            style={{ background: color }}
            onClick={() => send({ do: 'setColor', color })}
          />
        ))}
      </div>
    </>
  );
}
