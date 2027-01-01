export function Install() {
  return (
    <section className="in" id="install">
      <h2>Install Hass Tiles</h2>
      <div className="ways">
        <article>
          <h3>From Google Play</h3>
          <p>The easiest way, and updates come by themselves.</p>
          <a
            className="button"
            href="https://play.google.com/store/apps/details?id=io.github.kopecmi8.hasstiles"
          >
            Get it on Google Play
          </a>
        </article>
        <article>
          <h3>From GitHub</h3>
          <p>
            Download the APK and open it on your phone. For automatic updates, add{' '}
            <a href="https://github.com/kopecmi8/hass-tiles">the project's address</a> to{' '}
            <a href="https://github.com/ImranR98/Obtainium">Obtainium</a>.
          </p>
          <a className="button" href="https://github.com/kopecmi8/hass-tiles/releases/latest">
            Download the APK
          </a>
        </article>
      </div>
      <p className="need">You need a phone with Android 8 or newer and your own Home Assistant.</p>
    </section>
  );
}
