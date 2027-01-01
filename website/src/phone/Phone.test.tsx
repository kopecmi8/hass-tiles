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

it('counts a click alone as a touch, as from a screen reader', () => {
  act(() => comeIntoView());
  press('Toggle Bedroom');
  wait(4000);
  expect(tile('bedroom')).toBe('BedroomOn · 40 %');
  wait(3000);
  expect(tile('garage')).toBe('Garage doorClosed');
});

it('keeps the focus on a button that has nothing to do any more, so Escape still closes the controls', () => {
  fireEvent.click(document.getElementById('tile-vacuum')!);
  const button = screen.getByRole('button', { name: 'Return home' });
  button.focus();
  fireEvent.click(button);
  expect(button).toHaveProperty('disabled', false);
  expect(button.getAttribute('aria-disabled')).toBe('true');
  expect(document.activeElement).toBe(button);
  fireEvent.keyDown(document.activeElement!, { key: 'Escape' });
  expect(screen.queryByRole('dialog')).toBeNull();
});

it('opens a garage door stopped halfway the rest of the way', () => {
  fireEvent.click(document.getElementById('tile-garage')!);
  press('Open');
  press('Stop');
  expect(tile('garage')).toBe('Garage doorOpen');
  press('Open');
  expect(tile('garage')).toBe('Garage doorOpening');
});

it('turns the dial only from its ring', () => {
  fireEvent.click(document.getElementById('tile-heating')!);
  const dial = document.querySelector<HTMLElement>('.dial')!;
  dial.getBoundingClientRect = () => new DOMRect(0, 0, 200, 200);
  dial.setPointerCapture = () => {};
  const target = () => dial.querySelector('strong')!.textContent;
  fireEvent.pointerDown(dial, { clientX: 130, clientY: 100 }); // the number in the middle
  expect(target()).toBe('21.5°C');
  fireEvent.pointerDown(dial, { clientX: 100, clientY: 10 }); // the top of the ring
  expect(target()).toBe('21.0°C');
});
