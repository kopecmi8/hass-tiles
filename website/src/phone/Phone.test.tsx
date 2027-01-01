import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { Phone } from './Phone';

let comeIntoView: () => void;

beforeEach(() => {
  vi.useFakeTimers();
  vi.stubGlobal('matchMedia', () => ({ matches: false }));
  vi.stubGlobal(
    'IntersectionObserver',
    class {
      constructor(callback: (entries: { isIntersecting: boolean }[]) => void) {
        comeIntoView = () => callback([{ isIntersecting: true }]);
      }
      observe() {}
      disconnect() {}
    },
  );
  render(<Phone />);
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }));
// In steps, as React has to draw before what it starts can count down.
const wait = (ms: number) => {
  for (let passed = 0; passed < ms; passed += 100) act(() => vi.advanceTimersByTime(100));
};
const tile = (id: string) => document.getElementById(`tile-${id}`)!.textContent;

it('toggles a light by its icon', () => {
  press('Toggle Kitchen');
  expect(tile('kitchen')).toBe('KitchenOff');
});

it('opens and closes the garage door in its own time', () => {
  press('Toggle Garage door');
  expect(tile('garage')).toBe('Garage doorOpening');
  wait(2200);
  expect(tile('garage')).toBe('Garage doorOpen');
  press('Toggle Garage door');
  wait(1000);
  press('Toggle Garage door'); // turned around, it starts anew
  wait(2000);
  expect(tile('garage')).toBe('Garage doorOpening');
});

it('opens the controls by a tile, also by the icon of a lock', () => {
  press('Open Front door');
  const controls = within(screen.getByRole('dialog', { name: 'Front door' }));
  fireEvent.click(controls.getByRole('button', { name: 'Unlock' }));
  expect(tile('door')).toBe('Front doorUnlocked');
  fireEvent.keyDown(screen.getByRole('dialog'), { key: 'Escape' });
  expect(screen.queryByRole('dialog')).toBeNull();
});

it('sets the brightness', () => {
  fireEvent.click(document.getElementById('tile-bedroom')!);
  fireEvent.change(screen.getByRole('slider'), { target: { value: '25' } });
  expect(tile('bedroom')).toBe('BedroomOn · 25 %');
});

it('changes things by itself once it is in view', () => {
  wait(10_000);
  expect(tile('bedroom')).toBe('BedroomOff');
  act(() => comeIntoView());
  wait(1500);
  expect(tile('bedroom')).toBe('BedroomOn · 40 %');
  wait(30_000);
  expect(tile('bedroom')).toBe('BedroomOff');
  expect(tile('garage')).toBe('Garage doorClosed');
});

it('leaves everything to the visitor after the first touch', () => {
  act(() => comeIntoView());
  fireEvent.pointerDown(screen.getByRole('group'));
  wait(30_000);
  expect(tile('bedroom')).toBe('BedroomOff');
  expect(screen.getByText('Try it: tap a light').className).toBe('try done');
});
