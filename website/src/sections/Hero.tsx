import type { ReactNode } from 'react';

/** The top of the page, with the phone beside the words. */
export function Hero({ children }: { children: ReactNode }) {
  return (
    <header className="top">
      <nav className="in">
        <a className="name" href="/">
          <img src="/images/site/icon.png" width="36" height="36" alt="" />
          Hass Tiles
        </a>
        <a href="#install">Install</a>
        <a href="https://github.com/kopecmi8/hass-tiles/blob/main/docs/guide.md">Guide</a>
        <a href="https://github.com/kopecmi8/hass-tiles">GitHub</a>
      </nav>
      <div className="in hero">
        <div className="words">
          <h1>Your Home Assistant, live on your home screen</h1>
          <p>
            Hass Tiles puts lights, heating, locks and sensors into one Android widget. When something changes
            at home, the widget changes with it.
          </p>
          <div className="get">
            <a href="https://play.google.com/store/apps/details?id=io.github.kopecmi8.hasstiles">
              Get it on Google Play
            </a>
            <a href="https://github.com/kopecmi8/hass-tiles/releases/latest">Download the APK</a>
          </div>
          <p className="small">Free and open source.</p>
        </div>
        {children}
      </div>
    </header>
  );
}
