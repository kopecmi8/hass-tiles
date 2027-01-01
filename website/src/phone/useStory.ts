import { type Dispatch, type RefObject, useEffect } from 'react';
import type { HomeAction } from './home';

/** What changes at home by itself, each after a pause in ms, to show that the widget is live. */
const STORY: [pause: number, change: HomeAction][] = [
  [1500, { entity: 'bedroom', command: { do: 'toggle' } }],
  [2000, { outside: 4.4 }],
  [2000, { entity: 'garage', command: { do: 'open' } }],
  [5000, { entity: 'garage', command: { do: 'close' } }],
  [3500, { entity: 'bedroom', command: { do: 'toggle' } }],
];

/**
 * Plays the story once, when the phone comes into view, until someone touches it. Not for those who
 * asked for less motion.
 */
export function useStory(
  phone: RefObject<HTMLElement | null>,
  touched: boolean,
  change: Dispatch<HomeAction>,
) {
  useEffect(() => {
    if (touched || !phone.current || matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const timers: number[] = [];
    const inView = new IntersectionObserver(
      (entries) => {
        if (!entries.some((entry) => entry.isIntersecting)) return;
        inView.disconnect();
        let at = 0;
        for (const [pause, action] of STORY) {
          at += pause;
          timers.push(window.setTimeout(() => change(action), at));
        }
      },
      { threshold: 0.5 },
    );
    inView.observe(phone.current);
    return () => {
      inView.disconnect();
      timers.forEach(clearTimeout);
    };
  }, [phone, touched, change]);
}
