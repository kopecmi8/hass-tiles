export function Features() {
  return (
    <section className="in">
      <h2>One widget for the whole home</h2>
      <div className="tiles">
        <article className="tile wide red">
          <div>
            <h3>Controls in one tap</h3>
            <p>
              Tap a tile and its controls open over the home screen: a thermostat dial, blinds, locks, alarms,
              media, fans, humidifiers, robot vacuums and mowers.
            </p>
          </div>
          <img
            className="low"
            loading="lazy"
            src="/images/site/thermostat.webp"
            width="697"
            height="1484"
            alt="Thermostat dial set to 21.5 °C with buttons for off and heat"
          />
        </article>
        <article className="tile wide yellow">
          <div>
            <h3>Lights in their own color</h3>
            <p>
              A light that's on tints its tile. Set its brightness, color temperature and color without
              opening an app.
            </p>
          </div>
          <img
            className="low"
            loading="lazy"
            src="/images/site/light.webp"
            width="697"
            height="1484"
            alt="Living room light with sliders for brightness and color temperature and a row of colors"
          />
        </article>
        <article className="tile violet">
          <div>
            <h3>Groups for rooms</h3>
            <p>
              One tile sums up a room: how many lights are on, how warm it is. Tap it for everything inside,
              with buttons to play, open or lock.
            </p>
          </div>
          <img
            loading="lazy"
            src="/images/site/groups.webp"
            width="697"
            height="1547"
            alt="Four group tiles: living room, kitchen, office and bedroom"
          />
        </article>
        <article className="tile teal">
          <div>
            <h3>Only what matters now</h3>
            <p>
              Show the alarm once everyone has left, or the garage door only while it's open. The other tiles
              take the room.
            </p>
          </div>
          <img
            loading="lazy"
            src="/images/site/away.webp"
            width="697"
            height="1547"
            alt="A widget while nobody is home: alarm armed, front door locked, garage door open, vacuum cleaning"
          />
        </article>
        <article className="tile orange">
          <div>
            <h3>History of a sensor</h3>
            <p>
              Tap a temperature for a graph of its last day, week or month. Doors and motion have a timeline.
            </p>
          </div>
          <img
            className="low"
            loading="lazy"
            src="/images/site/history.webp"
            width="697"
            height="1484"
            alt="Seven-day graph of the outside temperature"
          />
        </article>
        <article className="tile wide blue">
          <div>
            <h3>Tiles like your apps</h3>
            <p>
              Round icons with names sit among your apps like one of them. A tap switches the light or runs
              the scene.
            </p>
          </div>
          <img
            loading="lazy"
            src="/images/site/apps.webp"
            width="697"
            height="1547"
            alt="Round Hass Tiles icons for lights and heating in rows with ordinary apps"
          />
        </article>
        <article className="tile wide orange">
          <div>
            <h3>Any size you like</h3>
            <p>
              From one cell to the whole screen. Tiles get smaller so that all of them fit, and the background
              can be transparent, or the tiles too, like tinted glass.
            </p>
          </div>
          <img
            loading="lazy"
            src="/images/site/sizes.webp"
            width="697"
            height="1547"
            alt="Three widgets of different sizes, one of them a single row of icons"
          />
        </article>
      </div>
    </section>
  );
}
