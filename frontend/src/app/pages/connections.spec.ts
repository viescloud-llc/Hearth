import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideApiConfiguration } from '../api/api-configuration';
import { HouseholdsStore } from '../core/households-store';
import { Session } from '../core/session';
import { Connections, navigation } from './connections';

const STATUS = { name: 'Hearth', version: '1', setupRequired: false, registrationEnabled: false, googleConfigured: true };
const USER = { id: 'u1', username: 'olivia', displayName: 'Olivia', instanceAdmin: false };
const ACTIVE = { id: 'c1', provider: 'google', accountLabel: 'olivia@example.org', state: 'ACTIVE' };
const BROKEN = { id: 'c2', provider: 'google', accountLabel: 'family@example.org', state: 'NEEDS_ATTENTION', householdId: 'h1', householdName: 'Home' };
const CALENDARS = [
  {
    id: 'k1', name: 'Olivia', access: 'OWNER', primary: true, eventCount: 12, lastSyncedAt: '2026-12-11T10:00:00Z',
    shares: [{ householdId: 'h1', permission: 'READ' }], shareableWith: ['h1'],
  },
  { id: 'k2', name: 'School', access: 'READER', primary: false, eventCount: 0, shares: [], shareableWith: ['h1'] },
];

describe('Connections', () => {
  let http: HttpTestingController;

  const tick = () => new Promise((resolve) => setTimeout(resolve));

  async function show(options: { status?: object; connections?: object[]; result?: string } = {}) {
    TestBed.configureTestingModule({
      imports: [Connections],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(Session).status.set({ ...STATUS, ...options.status });
    TestBed.inject(Session).user.set(USER);
    TestBed.inject(HouseholdsStore).households.set([
      { id: 'h1', name: 'Home', role: 'OWNER', profileId: 'p1' },
      { id: 'h2', name: 'Cabin', role: 'MEMBER', profileId: 'p2' },
    ]);
    const fixture = TestBed.createComponent(Connections);
    fixture.componentRef.setInput('result', options.result);
    await answerList(options.connections ?? []);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  async function answerList(connections: object[]) {
    await tick();
    http.expectOne('/api/connections').flush(connections);
    await tick();
    for (const call of http.match((request) => request.url.endsWith('/calendars'))) {
      call.flush(call.request.url.includes('c1') ? CALENDARS : []);
    }
    await tick();
    for (const call of http.match((request) => request.url === '/api/households/h1')) {
      call.flush({
        id: 'h1', name: 'Home', discoverable: true, role: 'OWNER', profileId: 'p1',
        profiles: [
          { id: 'p1', displayName: 'Olivia', colour: '#c2552d', role: 'OWNER' },
          { id: 'p9', displayName: 'Kid', colour: '#2e7d4f', role: 'MEMBER' },
        ],
      });
    }
    await tick();
  }

  const select = (page: HTMLElement, label: string) => page.querySelector(`select[aria-label="${label}"]`) as HTMLSelectElement;

  const button = (page: HTMLElement, text: string) =>
    Array.from(page.querySelectorAll('button')).find((b) => b.textContent?.trim() === text) as HTMLButtonElement;

  it('offers connecting for oneself and for households one manages, not for others', async () => {
    const page = await show();
    const labels = Array.from(page.querySelectorAll('p.actions button')).map((b) => b.textContent?.trim());
    expect(labels).toEqual(['Connect a Google account', 'Connect an account for Home']);
    expect(page.textContent).toContain('No accounts are connected yet.');
  });

  it('explains when Google is not set up instead of offering to connect', async () => {
    const page = await show({ status: { googleConfigured: false } });
    expect(page.textContent).toContain('Ask the instance admin');
    expect(button(page, 'Connect a Google account')).toBeUndefined();
  });

  it('sends the browser to the consent address Hearth returns', async () => {
    const page = await show();
    const visited: string[] = [];
    navigation.go = (url) => visited.push(url);
    button(page, 'Connect an account for Home').click();
    await tick();
    const start = http.expectOne('/api/connections/google/start');
    expect(start.request.body).toEqual({ householdId: 'h1' });
    start.flush({ authorizationUrl: 'https://accounts.google.com/consent' });
    await answerList([]);
    expect(visited).toEqual(['https://accounts.google.com/consent']);
  });

  it('lists accounts with their calendars, and asks to reconnect one Google no longer accepts', async () => {
    const page = await show({ connections: [ACTIVE, BROKEN] });
    const rows = Array.from(page.querySelectorAll('.rows > .row')).map((row) => row.textContent?.replace(/\s+/g, ' ') ?? '');
    expect(rows[0]).toContain('olivia@example.org · Google · yours');
    expect(rows[0]).toContain('Olivia can change · 12 events');
    expect(rows[0]).toContain('School read only · being copied');
    expect(rows[0]).toContain('Refresh now');
    expect(rows[1]).toContain('owned by Home');
    expect(rows[1]).toContain('Connect it again');
    expect(rows[1]).not.toContain('Refresh now');
  });

  it('reports the outcome carried back from Google', async () => {
    expect((await show({ result: 'connected' })).querySelector('.message.ok')?.textContent).toContain('is connected');
    TestBed.resetTestingModule();
    expect((await show({ result: 'declined' })).querySelector('.message.problem')?.textContent).toContain('not granted');
    TestBed.resetTestingModule();
    expect((await show({ result: 'failed' })).querySelector('.message.problem')?.textContent).toContain('failed');
  });

  it('disconnects only after confirmation', async () => {
    const page = await show({ connections: [ACTIVE] });
    button(page, 'Disconnect').click();
    await tick();
    http.expectNone((request) => request.method === 'DELETE');
    expect(page.textContent).toContain('every copy of its calendars is deleted from Hearth');
    button(page, 'Yes, disconnect').click();
    await tick();
    http.expectOne({ method: 'DELETE', url: '/api/connections/c1' }).flush(null);
    await answerList([]);
    expect(page.textContent).toContain('No accounts are connected yet.');
  });

  it('shows how each calendar is shared and offers changing only where the account may change it', async () => {
    const page = await show({ connections: [ACTIVE] });
    expect(select(page, 'Share Olivia with Home').value).toBe('READ');
    expect(Array.from(select(page, 'Share Olivia with Home').options).map((o) => o.text)).toEqual(['Not shared', 'Can view', 'Can view and change']);
    expect(select(page, 'Share School with Home').value).toBe('');
    expect(Array.from(select(page, 'Share School with Home').options).map((o) => o.text)).toEqual(['Not shared', 'Can view']);
    // Tagging is offered only for a calendar that is shared.
    expect(Array.from(select(page, 'Who Olivia is about in Home').options).map((o) => o.text)).toEqual(['Nobody in particular', 'Olivia', 'Kid']);
    expect(select(page, 'Who School is about in Home')).toBeNull();
  });

  it('shares, tags and stops sharing through the API', async () => {
    const page = await show({ connections: [ACTIVE] });
    const change = async (label: string, value: string) => {
      const control = select(page, label);
      control.value = value;
      control.dispatchEvent(new Event('change'));
      await tick();
    };

    await change('Share School with Home', 'READ');
    const shared = http.expectOne({ method: 'PUT', url: '/api/calendars/k2/shares/h1' });
    expect(shared.request.body).toEqual({ permission: 'READ', taggedProfileId: undefined });
    shared.flush({ householdId: 'h1', permission: 'READ' });
    await answerList([ACTIVE]);

    await change('Who Olivia is about in Home', 'p9');
    const tagged = http.expectOne({ method: 'PUT', url: '/api/calendars/k1/shares/h1' });
    expect(tagged.request.body).toEqual({ permission: 'READ', taggedProfileId: 'p9' });
    tagged.flush({ householdId: 'h1', permission: 'READ', taggedProfileId: 'p9' });
    await answerList([ACTIVE]);

    await change('Share Olivia with Home', '');
    http.expectOne({ method: 'DELETE', url: '/api/calendars/k1/shares/h1' }).flush(null);
    await answerList([ACTIVE]);
  });
});
