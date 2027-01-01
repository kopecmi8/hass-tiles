// The phone at the top of the website: a widget to try, with a made-up home. It draws over the picture
// in .phone, which stays when scripts are off. Nothing is loaded, sent or stored.
// Looks and taps follow the app: an icon toggles, a tile opens the controls (widget/EntityPresenter.kt,
// ui/Controls.kt). Sizes are in the picture's pixels (697 wide), see .demo in site.css.
(() => {
const ICONS = { // Material Design Icons, as in the app
  bulb: 'M12,2A7,7 0 0,0 5,9C5,11.38 6.19,13.47 8,14.74V17A1,1 0 0,0 9,18H15A1,1 0 0,0 16,17V14.74C17.81,13.47 19,11.38 19,9A7,7 0 0,0 12,2M9,21A1,1 0 0,0 10,22H14A1,1 0 0,0 15,21V20H9V21Z',
  bulbOff: 'M12,2C9.76,2 7.78,3.05 6.5,4.68L16.31,14.5C17.94,13.21 19,11.24 19,9A7,7 0 0,0 12,2M3.28,4L2,5.27L5.04,8.3C5,8.53 5,8.76 5,9C5,11.38 6.19,13.47 8,14.74V17A1,1 0 0,0 9,18H14.73L18.73,22L20,20.72L3.28,4M9,20V21A1,1 0 0,0 10,22H14A1,1 0 0,0 15,21V20H9Z',
  temp: 'M15 13V5A3 3 0 0 0 9 5V13A5 5 0 1 0 15 13M12 4A1 1 0 0 1 13 5V8H11V5A1 1 0 0 1 12 4Z',
  water: 'M12,3.25C12,3.25 6,10 6,14C6,17.32 8.69,20 12,20A6,6 0 0,0 18,14C18,10 12,3.25 12,3.25M14.47,9.97L15.53,11.03L9.53,17.03L8.47,15.97M9.75,10A1.25,1.25 0 0,1 11,11.25A1.25,1.25 0 0,1 9.75,12.5A1.25,1.25 0 0,1 8.5,11.25A1.25,1.25 0 0,1 9.75,10M14.25,14.5A1.25,1.25 0 0,1 15.5,15.75A1.25,1.25 0 0,1 14.25,17A1.25,1.25 0 0,1 13,15.75A1.25,1.25 0 0,1 14.25,14.5Z',
  flash: 'M7,2V13H10V22L17,10H13L17,2H7Z',
  heat: 'M16.95,16.95L14.83,14.83C15.55,14.1 16,13.1 16,12C16,11.26 15.79,10.57 15.43,10L17.6,7.81C18.5,9 19,10.43 19,12C19,13.93 18.22,15.68 16.95,16.95M12,5C13.57,5 15,5.5 16.19,6.4L14,8.56C13.43,8.21 12.74,8 12,8A4,4 0 0,0 8,12C8,13.1 8.45,14.1 9.17,14.83L7.05,16.95C5.78,15.68 5,13.93 5,12A7,7 0 0,1 12,5M12,2A10,10 0 0,0 2,12A10,10 0 0,0 12,22A10,10 0 0,0 22,12C22,6.47 17.5,2 12,2Z',
  lock: 'M12,17A2,2 0 0,0 14,15C14,13.89 13.1,13 12,13A2,2 0 0,0 10,15A2,2 0 0,0 12,17M18,8A2,2 0 0,1 20,10V20A2,2 0 0,1 18,22H6A2,2 0 0,1 4,20V10C4,8.89 4.9,8 6,8H7V6A5,5 0 0,1 12,1A5,5 0 0,1 17,6V8H18M12,3A3,3 0 0,0 9,6V8H15V6A3,3 0 0,0 12,3Z',
  unlock: 'M18 1C15.24 1 13 3.24 13 6V8H4C2.9 8 2 8.89 2 10V20C2 21.11 2.9 22 4 22H16C17.11 22 18 21.11 18 20V10C18 8.9 17.11 8 16 8H15V6C15 4.34 16.34 3 18 3C19.66 3 21 4.34 21 6V8H23V6C23 3.24 20.76 1 18 1M10 13C11.1 13 12 13.89 12 15C12 16.11 11.11 17 10 17C8.9 17 8 16.11 8 15C8 13.9 8.9 13 10 13Z',
  garage: 'M19,20H17V11H7V20H5V9L12,5L19,9V20M8,12H16V14H8V12M8,15H16V17H8V15M16,18V20H8V18H16Z',
  garageOpen: 'M19,20H17V11H7V20H5V9L12,5L19,9V20M8,12H16V14H8V12Z',
  valve: 'M4 22H2V2H4M22 2H20V22H22M11 4V9.18A3 3 0 0 0 11 14.82V20H13V14.82A3 3 0 0 0 13 9.18V4Z',
  valveOff: 'M22 2V22H20V13H14.82A3 3 0 0 1 9.18 13H4V22H2V2H4V11H9.18A3 3 0 0 1 14.82 11H20V2Z',
  vacuum: 'M12,2C14.65,2 17.19,3.06 19.07,4.93L17.65,6.35C16.15,4.85 14.12,4 12,4C9.88,4 7.84,4.84 6.35,6.35L4.93,4.93C6.81,3.06 9.35,2 12,2M3.66,6.5L5.11,7.94C4.39,9.17 4,10.57 4,12A8,8 0 0,0 12,20A8,8 0 0,0 20,12C20,10.57 19.61,9.17 18.88,7.94L20.34,6.5C21.42,8.12 22,10.04 22,12A10,10 0 0,1 12,22A10,10 0 0,1 2,12C2,10.04 2.58,8.12 3.66,6.5M12,6A6,6 0 0,1 18,12C18,13.59 17.37,15.12 16.24,16.24L14.83,14.83C14.08,15.58 13.06,16 12,16C10.94,16 9.92,15.58 9.17,14.83L7.76,16.24C6.63,15.12 6,13.59 6,12A6,6 0 0,1 12,6M12,8A1,1 0 0,0 11,9A1,1 0 0,0 12,10A1,1 0 0,0 13,9A1,1 0 0,0 12,8Z',
  string: 'M22.56 11.39C22.36 10.59 21.82 9.85 21.05 9.44L20.63 7.74C21.11 7.58 21.57 7.41 22 7.23V5C20 6.07 16.53 7.03 12 7.03S4 6.07 2 5V7.23C2.43 7.41 2.89 7.58 3.37 7.74L2.95 9.44C2.18 9.85 1.64 10.59 1.44 11.39C.905 13.57 .385 17.31 2.92 17.93C4 18.2 6 17.89 7.27 12.82C7.46 12 7.33 11.12 6.84 10.39L7.26 8.67C8.14 8.81 9.05 8.9 10 8.96V10.74C9.35 11.33 9 12.17 9 13C9 15.24 9.39 19 12 19C13.12 19 15 18.22 15 13C15 12.17 14.65 11.33 14 10.74V8.96C14.95 8.9 15.86 8.81 16.74 8.67L17.16 10.39C16.67 11.12 16.54 12 16.73 12.82C18 17.89 20 18.2 21.08 17.93C23.61 17.31 23.09 13.57 22.56 11.39M5.81 12.47C5.81 12.47 4.74 16.84 3.28 16.5C1.82 16.12 2.9 11.75 2.9 11.75S3.26 10.29 4.71 10.65 5.81 12.47 5.81 12.47M12 17.5C10.5 17.5 10.5 13 10.5 13S10.5 11.5 12 11.5 13.5 13 13.5 13 13.5 17.5 12 17.5M20.72 16.5C19.27 16.84 18.19 12.47 18.19 12.47S17.83 11 19.29 10.65 21.1 11.75 21.1 11.75 22.18 16.12 20.72 16.5Z',
  up: 'M13,20H11V8L5.5,13.5L4.08,12.08L12,4.16L19.92,12.08L18.5,13.5L13,8V20Z',
  down: 'M11,4H13V16L18.5,10.5L19.92,11.92L12,19.84L4.08,11.92L5.5,10.5L11,16V4Z',
  stop: 'M18,18H6V6H18V18Z',
  play: 'M8,5.14V19.14L19,12.14L8,5.14Z',
  pause: 'M14,19H18V5H14M6,19H10V5H6V19Z',
  home: 'M15 13L11 17V14H2V12H11V9L15 13M5 20V16H7V18H17V10.19L12 5.69L7.21 10H4.22L12 3L22 12H19V20H5Z',
  power: 'M16.56,5.44L15.11,6.89C16.84,7.94 18,9.83 18,12A6,6 0 0,1 12,18A6,6 0 0,1 6,12C6,9.83 7.16,7.94 8.88,6.88L7.44,5.44C5.36,6.88 4,9.28 4,12A8,8 0 0,0 12,20A8,8 0 0,0 20,12C20,9.28 18.64,6.88 16.56,5.44M13,3H11V13H13',
  fire: 'M17.66 11.2C17.43 10.9 17.15 10.64 16.89 10.38C16.22 9.78 15.46 9.35 14.82 8.72C13.33 7.26 13 4.85 13.95 3C13 3.23 12.17 3.75 11.46 4.32C8.87 6.4 7.85 10.07 9.07 13.22C9.11 13.32 9.15 13.42 9.15 13.55C9.15 13.77 9 13.97 8.8 14.05C8.57 14.15 8.33 14.09 8.14 13.93C8.08 13.88 8.04 13.83 8 13.76C6.87 12.33 6.69 10.28 7.45 8.64C5.78 10 4.87 12.3 5 14.47C5.06 14.97 5.12 15.47 5.29 15.97C5.43 16.57 5.7 17.17 6 17.7C7.08 19.43 8.95 20.67 10.96 20.92C13.1 21.19 15.39 20.8 17.03 19.32C18.86 17.66 19.5 15 18.56 12.72L18.43 12.46C18.22 12 17.66 11.2 17.66 11.2M14.5 17.5C14.22 17.74 13.76 18 13.4 18.1C12.28 18.5 11.16 17.94 10.5 17.28C11.69 17 12.4 16.12 12.61 15.23C12.78 14.43 12.46 13.77 12.33 13C12.21 12.26 12.23 11.63 12.5 10.94C12.69 11.32 12.89 11.7 13.13 12C13.9 13 15.11 13.44 15.37 14.8C15.41 14.94 15.43 15.08 15.43 15.23C15.46 16.05 15.1 16.95 14.5 17.5H14.5Z',
  minus: 'M19,13H5V11H19V13Z',
  plus: 'M19,13H13V19H11V13H5V11H11V5H13V11H19V13Z',
};
const COLORS = ['#ff3b30', '#ff9500', '#ffcc00', '#34c759', '#00c7be', '#007aff', '#af52de', '#ff2d55'];
const MOVE_MS = 2200; // how long the garage door and the valve take

const phone = document.querySelector('.phone');
if (!phone || !CSS.supports('width', '1cqw') || !CSS.supports('color', 'color-mix(in srgb, red, blue)')) return;

const light = (name, color, level, on = true) => ({ type: 'light', name, color, level, on });
const home = {
  living: light('Living room', '#ffb066', 80),
  kitchen: light('Kitchen', '#ffc107', 100),
  office: light('Office', '#4f70ff', 60),
  bedroom: light('Bedroom', '#ffc107', 40, false),
  heating: { type: 'climate', name: 'Heating', color: '#ff5722', on: true, target: 21.5, now: 20.5 },
  door: { type: 'lock', name: 'Front door', locked: true },
  garage: { type: 'cover', name: 'Garage door', color: '#9c27b0', state: 'Closed' },
  garden: { type: 'valve', name: 'Back garden', color: '#2196f3', state: 'Open', level: 70 },
  vacuum: { type: 'vacuum', name: 'Vacuum', color: '#009688', state: 'Cleaning' },
  lights: { type: 'switch', name: 'Garden lights', color: '#2196f3', on: true },
};
let outside = 4.3;
let opened = null; // the id whose controls are open

const icon = name => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${ICONS[name]}"/></svg>`;
const degrees = t => `${t.toFixed(1)} °C`;

/** What a tile shows: whether it's tinted, its color, icon and state. */
function look(e) {
  switch (e.type) {
    case 'light': return { on: e.on, color: e.color, icon: e.on ? 'bulb' : 'bulbOff', state: e.on ? `On · ${e.level} %` : 'Off' };
    case 'switch': return { on: e.on, color: e.color, icon: 'string', state: e.on ? 'On' : 'Off' };
    case 'climate': {
      const heats = e.on && e.target > e.now;
      return { on: e.on, color: e.color, icon: 'heat', state: `${!e.on ? 'Off' : heats ? 'Heating' : 'Idle'} · ${degrees(e.now)}` };
    }
    // A locked lock is green without tinting its tile.
    case 'lock': return { on: !e.locked, color: e.locked ? '#4caf50' : '#f44336', lit: true, icon: e.locked ? 'lock' : 'unlock', state: e.locked ? 'Locked' : 'Unlocked' };
    case 'cover': return { on: e.state !== 'Closed', color: e.color, icon: e.state === 'Closed' ? 'garage' : 'garageOpen', state: e.state };
    case 'valve': return { on: e.state !== 'Closed', color: e.color, icon: e.state === 'Closed' ? 'valveOff' : 'valve', state: e.state === 'Open' ? `Open · ${e.level} %` : e.state };
    case 'vacuum': return { on: e.state !== 'Docked', color: e.color, icon: 'vacuum', state: e.state };
  }
}

/** Opens or closes the garage door or the valve, which takes a while. */
function move(e, open) {
  clearTimeout(e.timer);
  e.state = open ? 'Opening' : 'Closing';
  e.timer = setTimeout(() => { e.state = open ? 'Open' : 'Closed'; if (open && e.level !== undefined) e.level = 100; draw(); }, MOVE_MS);
}

/** What a tap on the icon does; null when it opens the controls, as for a lock. */
function quick(e) {
  if (e.type === 'light' || e.type === 'switch') return () => { e.on = !e.on; };
  if (e.type === 'cover' || e.type === 'valve') return () => move(e, e.state === 'Closed' || e.state === 'Closing');
  return null;
}

const demo = document.createElement('div');
demo.className = 'demo';
demo.setAttribute('role', 'group');
demo.setAttribute('aria-label', 'A Hass Tiles widget to try, with a made-up home');
demo.innerHTML = `<div class="widget">
  <div class="chips"><span style="--c:#ff5722">${icon('temp')}<b></b></span><span style="--c:#03a9f4">${icon('water')}<b>54 %</b></span><span style="--c:#ffc107">${icon('flash')}<b></b></span></div>
  ${Object.entries(home).map(([id, e]) => `<div class="item" data-id="${id}"><button class="open"><b>${e.name}</b><span></span></button><button class="do"></button></div>`).join('')}
</div><p class="try">Try it: tap a light</p><div class="shade"></div><div class="sheet" role="dialog" tabindex="-1" hidden></div>`;
phone.append(demo);
phone.querySelector('img').alt = '';
const sheet = demo.querySelector('.sheet');
const shade = demo.querySelector('.shade');
const item = id => demo.querySelector(`[data-id="${id}"]`);

function draw() {
  for (const [id, e] of Object.entries(home)) {
    const l = look(e), el = item(id), act = el.querySelector('.do');
    el.classList.toggle('on', l.on);
    el.classList.toggle('lit', l.on || !!l.lit);
    el.style.setProperty('--c', l.color);
    el.querySelector('span').textContent = l.state;
    if (act.dataset.icon !== l.icon) { act.dataset.icon = l.icon; act.innerHTML = icon(l.icon); }
    act.setAttribute('aria-label', `${quick(e) ? 'Toggle' : 'Open'} ${e.name}`);
  }
  const [temp, , power] = demo.querySelectorAll('.chips b');
  temp.textContent = degrees(outside);
  const lit = Object.values(home).filter(e => e.type === 'light' && e.on);
  power.textContent = `${Math.round(388 + lit.reduce((sum, e) => sum + e.level / 10, 0))} W`;
  if (opened) drawSheet();
}

const slider = (label, key, value) => `<label>${label}<output>${value} %</output><input type="range" min="1" max="100" value="${value}" data-set="${key}" style="--v:${value}%"></label>`;
const button = (act, name, label, off) => `<button data-act="${act}"${off ? ' disabled' : ''}>${icon(name)}${label}</button>`;

function controls(e) {
  switch (e.type) {
    case 'light': return slider('Brightness', 'level', e.on ? e.level : 1)
      + `<p>Color</p><div class="colors">${COLORS.map(c => `<button data-color="${c}" style="background:${c}" aria-label="Color ${c}"></button>`).join('')}</div>`;
    case 'climate': {
      const [whole, tenth] = e.target.toFixed(1).split('.');
      return `<div class="dial"><svg viewBox="0 0 200 200" aria-hidden="true"><path class="track" pathLength="100" d="M36.4 163.6A90 90 0 1 1 163.6 163.6"/>${e.on ? `<path class="value" pathLength="100" stroke-dasharray="${share(e.target) * 100} 200" d="M36.4 163.6A90 90 0 1 1 163.6 163.6"/>` : ''}</svg>
        <div><em>${look(e).state.split(' · ')[0]}</em><strong>${whole}<small>.${tenth}°C</small></strong><em>${icon('temp')}${degrees(e.now)}</em></div></div>
        <div class="round"><button data-act="less" aria-label="Lower">${icon('minus')}</button><button data-act="more" aria-label="Higher">${icon('plus')}</button></div>
        <div class="modes"><button data-act="off" aria-pressed="${!e.on}">${icon('power')}Off</button><button data-act="heat" aria-pressed="${e.on}">${icon('fire')}Heat</button></div>`;
    }
    case 'lock': return `<div class="row">${button('lock', e.locked ? 'unlock' : 'lock', e.locked ? 'Unlock' : 'Lock')}</div>`;
    case 'cover': case 'valve': {
      const moving = e.state.endsWith('ing');
      const [up, down] = e.type === 'valve' ? ['valve', 'valveOff'] : ['up', 'down'];
      return `<div class="row">${button('open', up, 'Open', e.state === 'Open' && !(e.level < 100))}${button('stop', 'stop', 'Stop', !moving)}${button('close', down, 'Close', e.state === 'Closed')}</div>`;
    }
    case 'vacuum': return `<div class="row">${e.state === 'Cleaning' ? button('pause', 'pause', 'Pause') : button('start', 'play', 'Start')}${button('dock', 'home', 'Return home', e.state === 'Docked' || e.state === 'Returning')}</div>`;
    default: return '';
  }
}

const share = target => (target - 7) / 28; // the dial goes from 7 to 35 °C
const setTarget = (e, t) => { e.on = true; e.target = Math.min(35, Math.max(7, Math.round(t * 2) / 2)); };

const ACTS = {
  toggle: e => { e.on = !e.on; },
  less: e => setTarget(e, e.target - 0.5),
  more: e => setTarget(e, e.target + 0.5),
  off: e => { e.on = false; },
  heat: e => { e.on = true; },
  lock: e => { e.locked = !e.locked; },
  open: e => move(e, true),
  close: e => move(e, false),
  stop: e => { clearTimeout(e.timer); e.state = 'Open'; if (e.level !== undefined) e.level = 50; },
  start: e => { clearTimeout(e.timer); e.state = 'Cleaning'; },
  pause: e => { e.state = 'Paused'; },
  dock: e => { e.state = 'Returning'; e.timer = setTimeout(() => { e.state = 'Docked'; draw(); }, MOVE_MS); },
};

function drawSheet() {
  const e = home[opened], l = look(e);
  // Redrawing would take the focus and a slider out of the hand that holds it.
  const held = sheet.contains(document.activeElement) ? document.activeElement : null;
  if (held && held.type === 'range') {
    held.style.setProperty('--v', `${held.value}%`);
    held.previousElementSibling.textContent = `${held.value} %`;
    sheet.querySelector('.head span').textContent = l.state;
    return;
  }
  const act = held && held.dataset.act;
  sheet.setAttribute('aria-label', e.name);
  sheet.style.setProperty('--c', l.on || l.lit ? l.color : '#9e9e9e');
  const toggle = e.type === 'light' || e.type === 'switch';
  sheet.innerHTML = `<button class="grip" data-act="done" aria-label="Close controls"></button>
    <div class="head"><i>${icon(l.icon)}</i><div><b>${e.name}</b><span>${l.state}</span></div>${toggle ? `<button class="switch" role="switch" data-act="toggle" aria-checked="${e.on}" aria-label="${e.name}"></button>` : ''}</div>${controls(e)}`;
  if (held) ((act && sheet.querySelector(`[data-act="${act}"]:not(:disabled)`)) || sheet).focus({ preventScroll: true });
}

function openSheet(id) {
  opened = id;
  sheet.hidden = false;
  drawSheet();
  demo.classList.add('sheet-open');
  demo.querySelector('.widget').inert = true;
  sheet.focus({ preventScroll: true });
}

function closeSheet() {
  if (!opened) return;
  const id = opened;
  opened = null;
  demo.classList.remove('sheet-open');
  demo.querySelector('.widget').inert = false;
  sheet.hidden = true;
  item(id).querySelector('.open').focus({ preventScroll: true });
}

demo.addEventListener('click', event => {
  if (event.target === shade) return closeSheet();
  const pressed = event.target.closest('button');
  if (!pressed) return;
  if (sheet.contains(pressed)) {
    const e = home[opened];
    if (pressed.dataset.act === 'done') return closeSheet();
    if (pressed.dataset.color) { e.color = pressed.dataset.color; e.on = true; }
    else ACTS[pressed.dataset.act](e);
  } else {
    const id = pressed.closest('.item').dataset.id;
    const act = pressed.className === 'do' && quick(home[id]);
    if (!act) return openSheet(id);
    act();
  }
  draw();
});
sheet.addEventListener('input', event => {
  const e = home[opened];
  e.level = +event.target.value;
  e.on = true;
  event.target.focus({ preventScroll: true }); // Safari doesn't focus a slider by itself
  draw();
});
demo.addEventListener('keydown', event => { if (event.key === 'Escape') closeSheet(); });

// The thermostat's dial follows a finger, from the bottom left over the top to the bottom right.
let turning = false;
const turn = event => {
  const box = sheet.querySelector('.dial').getBoundingClientRect();
  const angle = Math.atan2(event.clientY - box.top - box.height / 2, event.clientX - box.left - box.width / 2) * 180 / Math.PI;
  const along = (angle - 135 + 360) % 360; // 0 at the start of the arc, 270 at its end
  setTarget(home[opened], 7 + 28 * (along > 315 ? 0 : Math.min(along, 270) / 270));
  draw();
};
sheet.addEventListener('pointerdown', event => {
  if (!event.target.closest('.dial')) return;
  turning = true;
  sheet.setPointerCapture(event.pointerId);
  turn(event);
});
sheet.addEventListener('pointermove', event => { if (turning && opened) turn(event); });
for (const end of ['pointerup', 'pointercancel']) sheet.addEventListener(end, () => { turning = false; });

// Until someone touches it, a few things change at home by themselves, once.
const story = [
  [1500, () => { home.bedroom.on = true; }],
  [2000, () => { outside = 4.4; }],
  [2000, () => move(home.garage, true)],
  [5000, () => move(home.garage, false)],
  [3500, () => { home.bedroom.on = false; }],
];
let next;
const tell = step => {
  if (step >= story.length) return;
  next = setTimeout(() => { story[step][1](); draw(); tell(step + 1); }, story[step][0]);
};
const touched = () => { clearTimeout(next); watch.disconnect(); demo.classList.add('touched'); };
const watch = new IntersectionObserver(([seen]) => {
  if (!seen.isIntersecting) return;
  watch.disconnect();
  if (!matchMedia('(prefers-reduced-motion: reduce)').matches) tell(0);
}, { threshold: 0.5 });
watch.observe(phone);
demo.addEventListener('pointerdown', touched, { once: true });
demo.addEventListener('keydown', event => { if (event.key !== 'Tab') touched(); });

draw();
})();
