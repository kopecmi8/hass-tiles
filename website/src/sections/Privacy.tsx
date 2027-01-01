export function Privacy() {
  return (
    <section className="in">
      <div className="safe">
        <div className="lead">
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M12,1L3,5V11C3,16.55 6.84,21.74 12,23C17.16,21.74 21,16.55 21,11V5L12,1M12,7C13.4,7 14.8,8.1 14.8,9.5V11C15.4,11 16,11.6 16,12.3V15.8C16,16.4 15.4,17 14.7,17H9.2C8.6,17 8,16.4 8,15.7V12.2C8,11.6 8.6,11 9.2,11V9.5C9.2,8.1 10.6,7 12,7M12,8.2C11.2,8.2 10.5,8.7 10.5,9.5V11H13.5V9.5C13.5,8.7 12.8,8.2 12,8.2Z" />
          </svg>
          <div>
            <h2>Private and secure</h2>
            <p>It talks only to your Home Assistant.</p>
          </div>
        </div>
        <div className="facts">
          <div>
            <h3>No one in between</h3>
            <p>
              No account, no ads and no analytics. The app sends nothing to its developer.{' '}
              <a href="https://github.com/kopecmi8/hass-tiles/blob/main/PRIVACY.md">Privacy policy</a>
            </p>
          </div>
          <div>
            <h3>Your token is protected</h3>
            <p>
              Your access token is stored encrypted, with a key kept in the Android Keystore, and goes only to
              your Home Assistant.
            </p>
          </div>
          <div>
            <h3>Open for anyone to check</h3>
            <p>
              All the code is public, and a Home Assistant user without admin rights is enough.{' '}
              <a href="https://github.com/kopecmi8/hass-tiles/blob/main/docs/access-token.md">
                How it handles your access
              </a>
            </p>
          </div>
        </div>
      </div>
    </section>
  );
}
