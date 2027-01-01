export function Install() {
  return (
    <section className="in" id="install">
      <p className="early">Early access</p>
      <h2>Install Hass Tiles</h2>
      <p className="soon">Coming soon to Google Play. Until then, there are two ways to get it.</p>
      <div className="ways">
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
        <article>
          <h3>From Google Play, as a tester</h3>
          <ol>
            <li>
              <span>
                Join the <a href="https://groups.google.com/g/hass-tiles-testers">testers group</a> with the
                Google account on your phone.
              </span>
            </li>
            <li>
              <span>
                <a href="https://play.google.com/apps/testing/io.github.kopecmi8.hasstiles">
                  Opt in to the test
                </a>
                .
              </span>
            </li>
            <li>
              <span>
                Install it from{' '}
                <a href="https://play.google.com/store/apps/details?id=io.github.kopecmi8.hasstiles">
                  Google Play
                </a>{' '}
                (the page opens only for testers) and keep it for at least 14 days. That helps the app get its
                public release.
              </span>
            </li>
          </ol>
        </article>
      </div>
      <p className="need">You need a phone with Android 8 or newer and your own Home Assistant.</p>
    </section>
  );
}
