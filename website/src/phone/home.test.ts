import { describe, expect, it } from 'vitest';
import { type Command, type Entity, type Home, homeReducer, initialHome, isMoving, power } from './home';

const after = (entity: string, ...commands: Command[]): Entity =>
  commands.reduce<Home>((home, command) => homeReducer(home, { entity, command }), initialHome).entities[
    entity
  ]!;

describe('homeReducer', () => {
  it('changes only the entity the command is for', () => {
    const home = homeReducer(initialHome, { entity: 'kitchen', command: { do: 'toggle' } });
    expect(home.entities.kitchen).toMatchObject({ on: false });
    expect(home.entities.office).toBe(initialHome.entities.office);
  });

  it('turns a light on with its brightness and with its color', () => {
    expect(after('bedroom', { do: 'setBrightness', brightness: 30 })).toMatchObject({
      on: true,
      brightness: 30,
    });
    expect(after('bedroom', { do: 'setColor', color: '#007aff' })).toMatchObject({
      on: true,
      color: '#007aff',
    });
  });

  it('keeps the target temperature on half degrees and within the dial', () => {
    expect(after('heating', { do: 'setTarget', target: 22.3 })).toMatchObject({ target: 22.5 });
    expect(after('heating', { do: 'setTarget', target: 99 })).toMatchObject({ target: 35 });
    expect(after('heating', { do: 'setTarget', target: 0 })).toMatchObject({ target: 7 });
  });

  it('opens the garage door, which takes a while', () => {
    const opening = after('garage', { do: 'toggle' });
    expect(opening).toMatchObject({ state: 'opening' });
    expect(isMoving(opening)).toBe(true);
    expect(after('garage', { do: 'toggle' }, { do: 'arrive' })).toMatchObject({ state: 'open' });
  });

  it('turns a moving garage door around', () => {
    expect(after('garage', { do: 'toggle' }, { do: 'toggle' })).toMatchObject({ state: 'closing' });
  });

  it('leaves a closed garage door closed', () => {
    expect(after('garage', { do: 'close' })).toMatchObject({ state: 'closed' });
  });

  it('stops a valve halfway, and opens it fully when left alone', () => {
    expect(after('garden', { do: 'close' }, { do: 'stop' })).toMatchObject({ state: 'open', position: 50 });
    expect(after('garden', { do: 'open' }, { do: 'arrive' })).toMatchObject({ state: 'open', position: 100 });
  });

  it('sends the vacuum home', () => {
    expect(after('vacuum', { do: 'returnToDock' }, { do: 'arrive' })).toMatchObject({ state: 'docked' });
  });

  it('leaves an entity alone when it does not know the command', () => {
    expect(after('door', { do: 'startCleaning' })).toEqual(initialHome.entities.door);
  });
});

it('counts the lights into the power', () => {
  expect(power(initialHome)).toBe(412);
  expect(power(homeReducer(initialHome, { entity: 'kitchen', command: { do: 'toggle' } }))).toBe(402);
});
