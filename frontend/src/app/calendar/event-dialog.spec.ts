import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideApiConfiguration } from '../api/api-configuration';
import { AvailableCalendar } from '../api/models/available-calendar';
import { Occurrence } from '../api/models/occurrence';
import { DialogRequest, EventDialog } from './event-dialog';

const OWN: AvailableCalendar = { id: 'c1', name: 'Olivia', level: 'WRITE', own: true };
const FAMILY: AvailableCalendar = { id: 'c3', name: 'Family', level: 'WRITE', own: false, householdName: 'Home' };
const SCHOOL: AvailableCalendar = { id: 'c2', name: 'School', level: 'READ', own: false };

const DENTIST: Occurrence = {
  id: 'dentist', calendarId: 'c1', calendarIds: ['c1'], summary: 'Dentist', allDay: false, recurring: false, tentative: false,
  canWrite: true, etag: '"v1"', location: 'High Street',
  startAt: new Date(2026, 11, 14, 9, 30).toISOString(), endAt: new Date(2026, 11, 14, 10, 15).toISOString(),
};
const SWIMMING: Occurrence = {
  ...DENTIST, id: 'swimming_20261222T160000Z', seriesId: 'swimming', summary: 'Swimming', recurring: true, etag: '"s1"', location: undefined,
};
const TERM: Occurrence = {
  id: 'term', calendarId: 'c2', calendarIds: ['c2'], summary: 'Term ends', allDay: true, recurring: false, tentative: false, canWrite: false,
  startDate: '2026-12-18', endDate: '2026-12-19',
};

describe('EventDialog', () => {
  let fixture: ComponentFixture<EventDialog>;
  let http: HttpTestingController;
  let page: HTMLElement;
  let closed: boolean[];

  const tick = () => new Promise((resolve) => setTimeout(resolve));

  async function open(request: DialogRequest) {
    TestBed.configureTestingModule({
      imports: [EventDialog],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EventDialog);
    fixture.componentRef.setInput('request', request);
    fixture.componentRef.setInput('calendars', [OWN, SCHOOL, FAMILY]);
    fixture.componentRef.setInput('writable', [OWN, FAMILY]);
    closed = [];
    fixture.componentInstance.closed.subscribe((changed) => closed.push(changed));
    await fixture.whenStable();
    page = fixture.nativeElement as HTMLElement;
  }

  const button = (text: string) => Array.from(page.querySelectorAll('button')).find((b) => b.textContent?.trim() === text) as HTMLButtonElement;
  const field = <T extends HTMLElement = HTMLInputElement>(name: string) => page.querySelector(`[name=${name}]`) as T;

  async function type(name: string, value: string) {
    const input = field(name);
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('change'));
    await fixture.whenStable();
  }

  async function press(text: string) {
    button(text).click();
    await tick();
    await fixture.whenStable();
  }

  it('shows an event the viewer cannot change without any way to change it', async () => {
    await open({ kind: 'show', occurrence: TERM });
    expect(page.querySelector('h2')?.textContent).toBe('Term ends');
    expect(page.textContent).toContain('all day');
    expect(page.textContent).toContain('School');
    expect(page.textContent).toContain('You can view this event but not change it.');
    expect(button('Edit')).toBeUndefined();
    expect(button('Delete')).toBeUndefined();
    button('Close').click();
    expect(closed).toEqual([false]);
  });

  it('creates an event in the chosen calendar, in the browser time zone', async () => {
    await open({ kind: 'create', date: new Date(2026, 11, 16, 18, 0), allDay: false });
    expect(Array.from(field<HTMLSelectElement>('calendarId').options).map((option) => option.text)).toEqual(['Olivia', 'Family (Home)']);
    await type('summary', "Parents' evening");
    await type('location', 'School hall');
    field<HTMLSelectElement>('calendarId').value = 'c3';
    field<HTMLSelectElement>('calendarId').dispatchEvent(new Event('change'));
    await press('Save');

    const call = http.expectOne({ method: 'POST', url: '/api/calendars/c3/events' });
    expect(call.request.body).toEqual({
      summary: "Parents' evening", location: 'School hall', description: '', allDay: false,
      start: '2026-12-16T18:00', end: '2026-12-16T19:00',
      timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone, repeat: 'NONE',
    });
    call.flush({ id: 'new1' });
    await tick();
    expect(closed).toEqual([true]);
  });

  it('keeps the length of an event when its start is moved, and refuses an end before the start', async () => {
    await open({ kind: 'create', date: new Date(2026, 11, 16, 18, 0), allDay: false });
    await type('startTime', '20:30');
    expect(field('endTime').value).toBe('21:30');
    await type('startDate', '2026-12-18');
    expect(field('endDate').value).toBe('2026-12-18');
    await type('endTime', '19:00');
    await press('Save');
    expect(page.querySelector('[role=alert]')?.textContent).toContain('must end after it starts');
    http.expectNone(() => true);
  });

  it('sends an all-day event with the day after its last day as the end', async () => {
    await open({ kind: 'create', date: new Date(2026, 11, 5), allDay: true });
    expect(field('startTime')).toBeNull();
    await type('summary', 'Trip');
    await type('endDate', '2026-12-06');
    await press('Save');
    const call = http.expectOne('/api/calendars/c1/events');
    expect(call.request.body).toMatchObject({ allDay: true, startDate: '2026-12-05', endDate: '2026-12-07' });
    expect(call.request.body.start).toBeUndefined();
    call.flush({ id: 'new2' });
  });

  it('edits an event, sending back the version it was shown', async () => {
    await open({ kind: 'show', occurrence: DENTIST });
    await press('Edit');
    expect(field('summary').value).toBe('Dentist');
    expect(field('startTime').value).toBe('09:30');
    expect(field('calendarId')).toBeNull();
    expect(page.textContent).not.toContain('This event repeats');
    await type('summary', 'Dentist (check-up)');
    await press('Save');
    const call = http.expectOne({ method: 'PUT', url: '/api/calendars/c1/events/dentist?scope=THIS' });
    expect(call.request.body).toMatchObject({ summary: 'Dentist (check-up)', etag: '"v1"', start: '2026-12-14T09:30', end: '2026-12-14T10:15' });
    call.flush(null);
    await tick();
    expect(closed).toEqual([true]);
  });

  it('asks whether a change to a repeating event is for this one or for all', async () => {
    await open({ kind: 'show', occurrence: SWIMMING });
    expect(page.textContent).toContain('repeats');
    await press('Edit');
    expect(page.textContent).toContain('This event repeats');
    const all = page.querySelector('input[name=scope][value=ALL]') as HTMLInputElement;
    all.click();
    all.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    await press('Save');
    http.expectOne({ method: 'PUT', url: '/api/calendars/c1/events/swimming_20261222T160000Z?scope=ALL' }).flush(null);
  });

  it('deletes only after confirmation, one occurrence by default', async () => {
    await open({ kind: 'show', occurrence: SWIMMING });
    await press('Delete');
    http.expectNone(() => true);
    expect(page.textContent).toContain('Only this event');
    await press('Yes, delete');
    const call = http.expectOne((request) => request.method === 'DELETE');
    expect(call.request.urlWithParams).toBe('/api/calendars/c1/events/swimming_20261222T160000Z?scope=THIS&etag=%22s1%22');
    call.flush(null);
    await tick();
    expect(closed).toEqual([true]);
  });

  it('explains when the event was changed elsewhere, stops editing, and has the screen behind reloaded', async () => {
    await open({ kind: 'show', occurrence: DENTIST });
    await press('Edit');
    await press('Save');
    http
      .expectOne((request) => request.method === 'PUT')
      .flush(JSON.stringify({ code: 'event-changed', detail: 'This event was changed somewhere else in the meantime.' }), { status: 409, statusText: 'Conflict' });
    await tick();
    await fixture.whenStable();
    expect(page.querySelector('[role=alert]')?.textContent).toContain('changed somewhere else');
    expect(field('summary')).toBeNull();
    button('Close').click();
    expect(closed).toEqual([true]);
  });
});
