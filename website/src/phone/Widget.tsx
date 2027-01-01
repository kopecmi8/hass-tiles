import { mdiFlash, mdiThermometer, mdiWaterPercent } from '@mdi/js';
import { withColor } from './color';
import { type Entity, type Home, power } from './home';
import { Icon } from './Icon';
import { degrees, lookOf, togglesOnTap } from './look';

interface WidgetProps {
  home: Home;
  /** Set while the controls cover the widget. */
  inert: boolean;
  onToggle: (id: string) => void;
  onOpen: (id: string) => void;
}

/** The Hass Tiles widget: readings in chips on top, tiles below. */
export function Widget({ home, inert, onToggle, onOpen }: WidgetProps) {
  return (
    <div className="widget" inert={inert}>
      <div className="chips">
        <Chip icon={mdiThermometer} color="#ff5722" text={degrees(home.outside)} />
        <Chip icon={mdiWaterPercent} color="#03a9f4" text={`${home.humidity} %`} />
        <Chip icon={mdiFlash} color="#ffc107" text={`${power(home)} W`} />
      </div>
      {Object.entries(home.entities).map(([id, entity]) => (
        <Tile key={id} id={id} entity={entity} onToggle={() => onToggle(id)} onOpen={() => onOpen(id)} />
      ))}
    </div>
  );
}

function Chip({ icon, color, text }: { icon: string; color: string; text: string }) {
  return (
    <span style={withColor(color)}>
      <Icon path={icon} />
      <b>{text}</b>
    </span>
  );
}

interface TileProps {
  id: string;
  entity: Entity;
  onToggle: () => void;
  onOpen: () => void;
}

function Tile({ id, entity, onToggle, onOpen }: TileProps) {
  const look = lookOf(entity);
  const toggles = togglesOnTap(entity);
  return (
    <div className={look.active ? 'item active' : 'item'} style={withColor(look.color)}>
      <button id={`tile-${id}`} className="open" onClick={onOpen}>
        <b>{entity.name}</b>
        <span>{look.state}</span>
      </button>
      <button
        className="toggle"
        aria-label={`${toggles ? 'Toggle' : 'Open'} ${entity.name}`}
        onClick={toggles ? onToggle : onOpen}
      >
        <Icon path={look.icon} />
      </button>
    </div>
  );
}
