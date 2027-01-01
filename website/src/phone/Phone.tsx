import { useRef, useState } from 'react';
import './phone.css';
import { Sheet } from './Sheet';
import type { HomeAction } from './home';
import { useHome } from './useHome';
import { useStory } from './useStory';
import { Widget } from './Widget';

/**
 * A phone with a widget to try, with a made-up home. Looks and taps follow the app: an icon toggles,
 * a tile opens its controls. Nothing is loaded, sent or stored.
 */
export function Phone() {
  const phone = useRef<HTMLDivElement>(null);
  const [home, change] = useHome();
  const [openId, setOpenId] = useState<string>();
  const [touched, setTouched] = useState(false);
  useStory(phone, touched, change);

  // Also for a screen reader, which clicks without touching or pressing a key.
  const act = (action: HomeAction) => {
    setTouched(true);
    change(action);
  };
  const openControls = (id: string) => {
    setTouched(true);
    setOpenId(id);
  };

  const open = openId && home.entities[openId];
  const close = () => {
    setOpenId(undefined);
    // Back to the tile it was opened from, once the widget can take the focus again.
    requestAnimationFrame(() => document.getElementById(`tile-${openId}`)?.focus({ preventScroll: true }));
  };

  return (
    <div
      ref={phone}
      className="phone"
      role="group"
      aria-label="A Hass Tiles widget to try, with a made-up home"
      onPointerDown={() => setTouched(true)}
    >
      <img src="/images/site/home.webp" width="697" height="1547" alt="" />
      <div className="screen">
        <Widget
          home={home}
          inert={!!open}
          onToggle={(id) => act({ entity: id, command: { do: 'toggle' } })}
          onOpen={openControls}
        />
        <p className={touched ? 'try done' : 'try'}>Try it: tap a light</p>
        <div className={open ? 'shade shown' : 'shade'} onClick={close} />
        {openId && open && (
          <Sheet entity={open} send={(command) => act({ entity: openId, command })} onClose={close} />
        )}
      </div>
    </div>
  );
}
