import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideApiConfiguration } from '../api/api-configuration';
import { Household } from './household';

const PROFILES = [
  { id: 'p1', displayName: 'Olivia', colour: '#c2552d', role: 'OWNER', userId: 'u1', username: 'olivia', hasPin: false, pinLocked: false, kioskUnlock: false },
  { id: 'p2', displayName: 'Max', colour: '#2e7d4f', role: 'MAINTAINER', userId: 'u2', username: 'max', hasPin: false, pinLocked: false, kioskUnlock: false },
  { id: 'p3', displayName: 'Mia', colour: '#2f6fb3', role: 'MEMBER', userId: 'u3', username: 'mia', hasPin: true, pinLocked: false, kioskUnlock: false },
  { id: 'p4', displayName: 'Kid', colour: '#8a4fb0', role: 'MEMBER', hasPin: false, pinLocked: false, kioskUnlock: false },
];

describe('Household', () => {
  /** Shows the household as the given profile's owner sees it and returns each person's buttons. */
  async function show(role: string, profileId: string) {
    TestBed.configureTestingModule({
      imports: [Household],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Household);
    fixture.componentRef.setInput('id', 'h1');
    await fixture.whenStable();
    http
      .expectOne('/api/households/h1')
      .flush({ id: 'h1', name: 'Home', discoverable: true, role, profileId, profiles: PROFILES });
    for (let round = 0; round < 5; round++) {
      await new Promise((resolve) => setTimeout(resolve));
      http.match(() => true).forEach((call) => call.flush([]));
    }
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const buttons: Record<string, string[]> = {};
    page.querySelectorAll('.rows:first-of-type > .row').forEach((row) => {
      const name = row.querySelector('strong')?.textContent ?? '';
      buttons[name] = Array.from(row.querySelectorAll('.actions button')).map((button) => button.textContent?.trim() ?? '');
    });
    return { page, buttons };
  }

  it('gives a member only their own profile and the way out', async () => {
    const { page, buttons } = await show('MEMBER', 'p3');
    expect(buttons).toEqual({ Olivia: [], Max: [], Mia: ['Edit', 'Kiosk PIN', 'Leave'], Kid: [] });
    expect(page.textContent).not.toContain('Add someone with a login');
    expect(page.textContent).not.toContain('Household settings');
    expect(page.textContent).not.toContain('Delete household');
  });

  it('lets a maintainer manage members and profiles without a login, but not roles or the owner', async () => {
    const { page, buttons } = await show('MAINTAINER', 'p2');
    expect(buttons).toEqual({
      Olivia: [],
      Max: ['Edit', 'Kiosk PIN', 'Leave'],
      Mia: ['Remove'],
      Kid: ['Edit', 'Kiosk PIN', 'Link to a user', 'Remove'],
    });
    expect(page.textContent).toContain('Add someone with a login');
    expect(page.textContent).toContain('Household settings');
    expect(page.textContent).not.toContain('Delete household');
  });

  it('lets the owner appoint maintainers, transfer ownership and delete, but not leave', async () => {
    const { page, buttons } = await show('OWNER', 'p1');
    expect(buttons).toEqual({
      Olivia: ['Edit', 'Kiosk PIN'],
      Max: ['Remove maintainer role', 'Make owner', 'Remove'],
      Mia: ['Make maintainer', 'Remove'],
      Kid: ['Edit', 'Kiosk PIN', 'Link to a user', 'Remove'],
    });
    expect(page.textContent).toContain('Delete household');
  });

  it('offers the family calendar to everyone and kiosk screens only to those who manage', async () => {
    const member = await show('MEMBER', 'p3');
    expect(member.page.querySelector('a.button')?.getAttribute('href')).toBe('/households/h1/calendar');
    expect(member.page.textContent).not.toContain('Kiosk screens');
    TestBed.resetTestingModule();
    const owner = await show('OWNER', 'p1');
    expect(owner.page.textContent).toContain('Kiosk screens');
    expect(owner.page.querySelector('input[name=linkName]')).not.toBeNull();
  });

  it('lets people set their own kiosk PIN and choose whether it unlocks their calendars', async () => {
    const { page } = await show('MEMBER', 'p3');
    const http = TestBed.inject(HttpTestingController);
    const mia = Array.from(page.querySelectorAll('.rows:first-of-type > .row')).find((row) => row.querySelector('strong')?.textContent === 'Mia') as HTMLElement;
    (Array.from(mia.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Kiosk PIN') as HTMLButtonElement).click();
    await new Promise((resolve) => setTimeout(resolve));
    expect(mia.textContent).toContain('A PIN is set.');
    expect(mia.textContent).toContain('Change PIN');
    // Unlocking is offered only on one's own profile, once a PIN exists, and starts switched off.
    const unlock = mia.querySelector('input[name=kioskUnlock]') as HTMLInputElement;
    expect(unlock.checked).toBe(false);
    unlock.checked = true;
    unlock.dispatchEvent(new Event('change'));
    await new Promise((resolve) => setTimeout(resolve));
    const call = http.expectOne({ method: 'PUT', url: '/api/households/h1/profiles/p3/kiosk-unlock' });
    expect(call.request.body).toEqual({ enabled: true });
    call.flush(null);
  });
});
