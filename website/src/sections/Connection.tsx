export function Connection() {
  return (
    <section className="in">
      <h2>Connected wherever you are</h2>
      <div className="states">
        <article className="blue">
          <h3>At home and away</h3>
          <p>
            Leave home and the widget switches to your away address by itself. Come back and it's direct
            again.
          </p>
          <ul>
            <li className="is-home">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M10,20V14H14V20H19V12H22L12,3L2,12H5V20H10Z" />
              </svg>
              <span>
                <b>At home</b>Directly over your Wi-Fi
              </span>
            </li>
            <li className="is-away">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M19.35,10.03C18.67,6.59 15.64,4 12,4C9.11,4 6.6,5.64 5.35,8.03C2.34,8.36 0,10.9 0,14A6,6 0 0,0 6,20H19A5,5 0 0,0 24,15C24,12.36 21.95,10.22 19.35,10.03Z" />
              </svg>
              <span>
                <b>Away</b>Nabu Casa or your own domain
              </span>
            </li>
          </ul>
        </article>
        <article className="yellow">
          <h3>Live while you look</h3>
          <p>Changes show up right away while the screen is on. With it off, the app saves your battery.</p>
          <ul>
            <li className="is-live">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M7,2V13H10V22L17,10H13L17,2H7Z" />
              </svg>
              <span>
                <b>Screen on</b>Live connection
              </span>
              <i></i>
            </li>
            <li className="is-off">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M12 3a9 9 0 1 0 9 9c0-.46-.04-.92-.1-1.36a5.39 5.39 0 0 1-4.4 2.26 5.4 5.4 0 0 1-3.14-9.8C12.92 3.04 12.46 3 12 3z" />
              </svg>
              <span>
                <b>Screen off</b>Refreshes from time to time
              </span>
            </li>
          </ul>
        </article>
      </div>
    </section>
  );
}
