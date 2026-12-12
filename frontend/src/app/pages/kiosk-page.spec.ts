import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideApiConfiguration } from '../api/api-configuration';
import { KioskPage, kioskStream } from './kiosk-page';

const now = new Date();
const VIEW = {
  id: 'v1', layout: 'standard', theme: 'hearth', colourBy: 'CALENDAR',
  calendars: [{ shown: true, calendar: { id: 'c1', name: 'Olivia', colour: '#16a765', level: 'WRITE', own: false } }],
};
const EVENT = {
  id: 'dentist', calendarId: 'c1', calendarIds: ['c1'], summary: 'Dentist', allDay: false, recurring: false, tentative: false, canWrite: true,
  startAt: new Date(now.getFullYear(), now.getMonth(), now.getDate(), 9).toISOString(),
  endAt: new Date(now.getFullYear(), now.getMonth(), now.getDate(), 10).toISOString(),
};

/** Stands in for the browser's EventSource, so tests decide what the server says and when. */
class FakeStream {
  static last: FakeStream | null = null;
  static opened = 0;
  readyState = 1;
  onerror: (() => void) | null = null;
  closed = false;
  private readonly handlers = new Map<string, (() => void)[]>();

  constructor() {
    FakeStream.last = this;
    FakeStream.opened++;
  }

  addEventListener(name: string, handler: () => void) {
    this.handlers.set(name, [...(this.handlers.get(name) ?? []), handler]);
  }

  emit(name: string) {
    (this.handlers.get(name) ?? []).forEach((handler) => handler());
  }

  fail(permanently: boolean) {
    this.readyState = permanently ? 2 : 0;
    this.onerror?.();
  }

  close() {
    this.closed = true;
  }
}

describe('KioskPage', () => {
  let fixture: ComponentFixture<KioskPage>;
  let http: HttpTestingController;
  let page: HTMLElement;

  const tick = () => new Promise((resolve) => setTimeout(resolve));

  /** Answers every waiting call the way a healthy server would, until none are left. */
  async function serve(events: object[] = [EVENT]) {
    for (let round = 0; round < 6; round++) {
      await tick();
      for (const call of http.match(() => true)) {
        if (call.request.url.endsWith('/kiosk/view')) {
          call.flush(VIEW);
        } else if (call.request.url.endsWith('/kiosk/events')) {
          call.flush(events);
        } else if (call.request.url.endsWith('/kiosk/state')) {
          call.flush({ state: 'APPROVED', deviceName: 'Screen 1', householdName: 'Home', permission: 'READ' });
        }
      }
      await fixture.whenStable();
    }
  }

  async function start(state: object | number) {
    localStorage.setItem('hearth.calendar.display', 'agenda');
    FakeStream.last = null;
    FakeStream.opened = 0;
    kioskStream.open = () => new FakeStream() as unknown as EventSource;
    TestBed.configureTestingModule({
      imports: [KioskPage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(KioskPage);
    await tick();
    const call = http.expectOne('/api/kiosk/state');
    if (typeof state === 'number') {
      call.flush(JSON.stringify({ code: 'not-paired' }), { status: state, statusText: 'Refused' });
    } else {
      call.flush(state);
    }
    await tick();
    await fixture.whenStable();
    page = fixture.nativeElement as HTMLElement;
  }

  afterEach(() => localStorage.clear());

  const button = (text: string) => Array.from(page.querySelectorAll('button')).find((b) => b.textContent?.trim() === text) as HTMLButtonElement;

  async function press(text: string) {
    button(text).click();
    await tick();
    await fixture.whenStable();
  }

  const PROFILES = [
    { id: 'p1', displayName: 'Olivia', colour: '#c2552d', hasPin: false, canUnlock: false },
    { id: 'p2', displayName: 'Max', colour: '#2e7d4f', hasPin: true, canUnlock: true },
    { id: 'p3', displayName: 'Kid', colour: '#8a4fb0', hasPin: true, canUnlock: false },
  ];
  const later = () => new Date(Date.now() + 5 * 60 * 1000).toISOString();
  const WRITE = { state: 'APPROVED', deviceName: 'Screen 1', householdName: 'Home', permission: 'WRITE' };

  it('shows the family calendar of the paired household with a clock, and nothing to change on a view-only link', async () => {
    await start({ state: 'APPROVED', deviceName: 'Screen 1', householdName: 'Home', permission: 'READ' });
    await serve();
    expect(page.querySelector('.household')?.textContent).toBe('Home');
    expect(page.querySelector('.time')?.textContent).toMatch(/\d/);
    expect(page.textContent).toContain('Dentist');
    expect(page.querySelector('.offline')).toBeNull();
    expect(page.querySelector('.settings')).toBeNull();
    expect(button('New event')).toBeUndefined();
    // Even an event shared for changing is view-only here: the link does not allow more.
    (page.querySelector('.agenda-event') as HTMLElement).click();
    await fixture.whenStable();
    expect(Array.from(page.querySelectorAll('app-event-dialog button')).map((b) => b.textContent?.trim())).toEqual(['Close']);
    // Saying who you are is still offered: it is how someone unlocks their own calendars.
    expect(button('Who are you?')).toBeDefined();
  });

  it('reloads when the server says something changed', async () => {
    await start({ state: 'APPROVED', deviceName: 'Screen 1', householdName: 'Home', permission: 'READ' });
    await serve();
    expect(page.textContent).not.toContain('Party');
    FakeStream.last!.emit('changed');
    await serve([EVENT, { ...EVENT, id: 'party', summary: 'Party' }]);
    expect(page.textContent).toContain('Party');
  });

  it('keeps showing the last calendar while offline, says so, and catches up on reconnecting', async () => {
    await start({ state: 'APPROVED', deviceName: 'Screen 1', householdName: 'Home', permission: 'READ' });
    await serve();
    // The connection drops; the browser will retry by itself.
    FakeStream.last!.fail(false);
    await fixture.whenStable();
    expect(page.querySelector('.offline')?.textContent).toContain('Offline');
    expect(page.textContent).toContain('Dentist');
    expect(page.querySelector('[role=alert]')).toBeNull();

    FakeStream.last!.emit('connected');
    await serve([EVENT, { ...EVENT, id: 'party', summary: 'Party' }]);
    expect(page.querySelector('.offline')).toBeNull();
    expect(page.textContent).toContain('Party');
  });

  it('waits when the device still needs approval and starts by itself once approved', async () => {
    await start({ state: 'PENDING', deviceName: 'Screen 2', householdName: 'Home', permission: 'READ' });
    expect(page.textContent).toContain('Waiting for approval');
    expect(page.textContent).toContain('Screen 2');
    expect(page.querySelector('app-calendar-board')).toBeNull();
    FakeStream.last!.emit('changed');
    await serve();
    expect(page.textContent).not.toContain('Waiting for approval');
    expect(page.textContent).toContain('Dentist');
  });

  it('says the screen is not paired when it has no pairing or the pairing was revoked', async () => {
    await start(401);
    expect(page.textContent).toContain('This screen is not paired');
    expect(FakeStream.opened).toBe(0);
    TestBed.resetTestingModule();

    await start({ state: 'APPROVED', deviceName: 'Screen 1', householdName: 'Home', permission: 'READ' });
    await serve();
    const stream = FakeStream.last!;
    stream.emit('revoked');
    await tick();
    http.expectOne('/api/kiosk/state').flush(JSON.stringify({ code: 'not-paired' }), { status: 401, statusText: 'Unauthorized' });
    await tick();
    await fixture.whenStable();
    expect(page.textContent).toContain('This screen is not paired');
    expect(page.textContent).not.toContain('Dentist');
    expect(stream.closed).toBe(true);
  });

  it('asks who is there before a change, then makes it as that person', async () => {
    await start(WRITE);
    await serve();
    await press('New event');
    // Touch entry: days and times are picked, not typed.
    expect(page.querySelector('app-event-dialog input[type=date]')).toBeNull();
    expect(Array.from(page.querySelectorAll('app-event-dialog [aria-label=Day] .choice')).slice(0, 2).map((c) => c.textContent?.trim())).toEqual(['Today', 'Tomorrow']);
    expect(page.querySelectorAll('app-event-dialog [aria-label=Hour] .choice').length).toBeGreaterThan(10);
    await press('Save');

    // Nobody is identified yet: the picker opens instead of the change going out.
    http.expectOne('/api/kiosk/profiles').flush(PROFILES);
    await tick();
    await fixture.whenStable();
    expect(page.querySelector('.picker h2')?.textContent).toContain('Who are you?');
    expect(Array.from(page.querySelectorAll('.person')).map((person) => person.textContent?.replace(/\s+/g, ' ').trim())).toEqual(['OOlivia', 'MMax', 'KKid']);
    http.expectNone((request) => request.url.includes('/events') && request.method === 'POST');

    // Olivia has no PIN: picking her is enough.
    (page.querySelector('.person') as HTMLElement).click();
    await tick();
    const identify = http.expectOne('/api/kiosk/acting');
    expect(identify.request.body).toEqual({ profileId: 'p1', pin: undefined, unlock: false });
    identify.flush({ profileId: 'p1', displayName: 'Olivia', colour: '#c2552d', unlocked: false, expiresAt: later() });
    await tick();
    const create = http.expectOne((request) => request.method === 'POST' && request.url === '/api/kiosk/calendars/c1/events');
    expect(create.request.body.allDay).toBe(false);
    create.flush({ id: 'new1' });
    await serve();
    expect(page.querySelector('.picker')).toBeNull();
    expect(page.querySelector('.acting')?.textContent).toContain('Olivia');
    expect(button('Done')).toBeDefined();
    expect(button('Lock now')).toBeUndefined();
  });

  it('refuses the change when nobody says who they are', async () => {
    await start(WRITE);
    await serve();
    await press('New event');
    await press('Save');
    http.expectOne('/api/kiosk/profiles').flush(PROFILES);
    await tick();
    await fixture.whenStable();
    // The picker's own Cancel, not the one of the event dialog behind it.
    (Array.from(page.querySelectorAll('.picker button')).find((b) => b.textContent?.trim() === 'Cancel') as HTMLButtonElement).click();
    await tick();
    await fixture.whenStable();
    http.expectNone((request) => request.method === 'POST' && request.url.includes('/events'));
    expect(page.querySelector('app-event-dialog [role=alert]')?.textContent).toContain('Say who you are');
  });

  it('asks for the PIN of a profile that has one, and offers unlocking only to those who allowed it', async () => {
    await start(WRITE);
    await serve();
    await press('Who are you?');
    http.expectOne('/api/kiosk/profiles').flush(PROFILES);
    await tick();
    await fixture.whenStable();

    // The kid has a PIN but nothing to unlock.
    (page.querySelectorAll('.person')[2] as HTMLElement).click();
    await fixture.whenStable();
    expect(page.querySelector('.unlock')).toBeNull();
    await press('Someone else');

    (page.querySelectorAll('.person')[1] as HTMLElement).click();
    await fixture.whenStable();
    expect(page.querySelector('.picker h2')?.textContent).toContain('Max');
    expect(button('OK').disabled).toBe(true);
    for (const digit of ['1', '1', '1', '1']) {
      await press(digit);
    }
    expect(page.querySelectorAll('.dots .dot').length).toBe(4);
    await press('OK');
    http
      .expectOne('/api/kiosk/acting')
      .flush({ code: 'wrong-pin', detail: 'That PIN is not correct.' }, { status: 403, statusText: 'Forbidden' });
    await tick();
    await fixture.whenStable();
    expect(page.querySelector('.picker [role=alert]')?.textContent).toContain('not correct');
    expect(page.querySelectorAll('.dots .dot').length).toBe(0);

    const unlock = page.querySelector('.unlock input') as HTMLInputElement;
    unlock.checked = true;
    unlock.dispatchEvent(new Event('change'));
    for (const digit of ['2', '4', '6', '8']) {
      await press(digit);
    }
    await press('OK');
    const identify = http.expectOne('/api/kiosk/acting');
    expect(identify.request.body).toEqual({ profileId: 'p2', pin: '2468', unlock: true });
    identify.flush({ profileId: 'p2', displayName: 'Max', colour: '#2e7d4f', unlocked: true, expiresAt: later() });
    await serve();
    expect(page.querySelector('.acting.unlocked')?.textContent).toContain('own calendars showing');

    // "Lock now" puts his calendars away but keeps him identified; "Done" ends it.
    await press('Lock now');
    http.expectOne({ method: 'POST', url: '/api/kiosk/acting/lock' }).flush(null);
    await serve();
    expect(page.querySelector('.acting')?.textContent).toContain('Max');
    expect(page.querySelector('.acting.unlocked')).toBeNull();
    await press('Done');
    http.expectOne({ method: 'DELETE', url: '/api/kiosk/acting' }).flush(null);
    await serve();
    expect(page.querySelector('.acting')).toBeNull();
    expect(button('Who are you?')).toBeDefined();
  });

  it('shows who the server says is identified and forgets them when their time is up', async () => {
    await start({ ...WRITE, acting: { profileId: 'p1', displayName: 'Olivia', colour: '#c2552d', unlocked: false, expiresAt: new Date(Date.now() - 1000).toISOString() } });
    await serve();
    expect(page.querySelector('.acting')?.textContent).toContain('Olivia');
    // The page checks every few seconds; run that check now.
    (fixture.componentInstance as unknown as { expireIfIdle(): void }).expireIfIdle();
    await serve();
    expect(page.querySelector('.acting')).toBeNull();
  });
});
