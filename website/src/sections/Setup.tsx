export function Setup() {
  return (
    <section className="in" id="setup">
      <h2>Set up in four steps</h2>
      <div className="setup">
        <ol>
          <li>
            <div>
              <h3>Make a user for the app</h3>
              <p>
                In Home Assistant, go to <b>Settings → People → Add person</b> and turn on <b>Allow login</b>.
                Leave <b>Administrator</b> and <b>Local access only</b> off. You can use your own user too,
                this one just can't change your Home Assistant's settings.
              </p>
            </div>
          </li>
          <li>
            <div>
              <h3>Add the widget</h3>
              <p>
                Hold your finger on the home screen, tap <b>Widgets</b> and find <b>Hass Tiles</b>.
              </p>
            </div>
          </li>
          <li>
            <div>
              <h3>Sign in</h3>
              <p>
                Do it at home: the app finds Home Assistant on your Wi‑Fi and opens its login page. To use the
                widget when you're out, add your away address, from Nabu Casa or your own domain.
              </p>
            </div>
          </li>
          <li>
            <div>
              <h3>Pick what to show</h3>
              <p>
                Search by name, room or type, such as “kitchen lights”, and drag things into order. Tap one to
                change its name, its icon and what a tap does.
              </p>
            </div>
          </li>
        </ol>
        <img
          loading="lazy"
          src="/images/site/settings.webp"
          width="697"
          height="1336"
          alt="A widget's settings: a search field, the widget's name and look, and the list of its entities"
        />
      </div>
      <p className="need">
        The <a href="https://github.com/kopecmi8/hass-tiles/blob/main/docs/guide.md">guide</a> has the rest:
        groups, conditions, looks and what a tap does.
      </p>
    </section>
  );
}
