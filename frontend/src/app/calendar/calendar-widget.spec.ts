import { ComponentRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AvailableCalendar } from '../api/models/available-calendar';
import { Occurrence } from '../api/models/occurrence';
import { toIsoDate } from './calendar-model';
import { CalendarWidget } from './calendar-widget';

const OWN: AvailableCalendar = { id: 'c1', name: 'Olivia', colour: '#16a765', level: 'WRITE', own: true };
const SCHOOL: AvailableCalendar = { id: 'c2', name: 'School', colour: '#4285f4', level: 'READ', own: false };

/** Events placed relative to today, so the widget's opening screen always contains them. */
function today(hour: number, minute = 0): Date {
  const now = new Date();
  return new Date(now.getFullYear(), now.getMonth(), now.getDate(), hour, minute);
}

const OCCURRENCES: Occurrence[] = [
  {
    id: 'dentist', calendarId: 'c1', calendarIds: ['c1'], summary: 'Dentist', allDay: false, recurring: false, tentative: false, canWrite: true,
    startAt: today(9, 30).toISOString(), endAt: today(10, 15).toISOString(), location: 'High Street',
  },
  {
    id: 'term', calendarId: 'c2', calendarIds: ['c2'], summary: 'Term ends', allDay: true, recurring: false, tentative: false, canWrite: false,
    startDate: toIsoDate(today(0)), endDate: toIsoDate(new Date(today(0).getTime() + 36 * 3600 * 1000)),
  },
];

describe('CalendarWidget', () => {
  let fixture: ComponentFixture<CalendarWidget>;
  let ref: ComponentRef<CalendarWidget>;
  let page: HTMLElement;
  let ranges: { from: Date; to: Date }[];
  let opened: Occurrence[];
  let created: { date: Date; allDay: boolean }[];

  async function show(display: string) {
    localStorage.setItem('hearth.calendar.display', display);
    fixture = TestBed.createComponent(CalendarWidget);
    ref = fixture.componentRef;
    ref.setInput('occurrences', OCCURRENCES);
    ref.setInput('calendars', [OWN, SCHOOL]);
    ref.setInput('canCreate', true);
    ranges = [];
    opened = [];
    created = [];
    fixture.componentInstance.rangeChange.subscribe((range) => ranges.push(range));
    fixture.componentInstance.openEvent.subscribe((occurrence) => opened.push(occurrence));
    fixture.componentInstance.createAt.subscribe((request) => created.push(request));
    await fixture.whenStable();
    page = fixture.nativeElement as HTMLElement;
  }

  const button = (text: string) => Array.from(page.querySelectorAll('button')).find((b) => b.textContent?.trim() === text) as HTMLButtonElement;
  const text = (selector: string) => Array.from(page.querySelectorAll(selector)).map((element) => element.textContent?.replace(/\s+/g, ' ').trim());

  afterEach(() => localStorage.clear());

  it('shows the month with each event on its day and asks for the six weeks on screen', async () => {
    await show('month');
    expect(page.querySelectorAll('.cell').length).toBe(42);
    const cell = page.querySelector('.cell.today') as HTMLElement;
    const events = Array.from(cell.querySelectorAll('.event')).map((event) => event.textContent?.replace(/\s+/g, ' ').trim());
    // The all-day event leads; the timed one shows its start time.
    expect(events[0]).toBe('Term ends');
    expect(events[1]).toContain('Dentist');
    expect(ranges.length).toBe(1);
    expect((ranges[0].to.getTime() - ranges[0].from.getTime()) / 86400000).toBeCloseTo(42, 0);
  });

  it('marks events the viewer cannot change, in every display', async () => {
    for (const display of ['month', 'week', 'day', 'agenda']) {
      await show(display);
      const readOnly = Array.from(page.querySelectorAll('.read-only')).map((element) => element.textContent ?? '');
      expect(readOnly.length, display).toBeGreaterThan(0);
      expect(readOnly.every((content) => content.includes('Term ends')), display).toBe(true);
      expect(page.querySelector('[aria-label*="Term ends"][aria-label*="view only"], .agenda-event.read-only .lock'), display).not.toBeNull();
      TestBed.resetTestingModule();
    }
  });

  it('draws the week as seven day columns with timed events placed by the clock', async () => {
    await show('week');
    expect(page.querySelectorAll('.column').length).toBe(7);
    const block = page.querySelector('.column.today .block') as HTMLElement;
    expect(block.textContent).toContain('Dentist');
    // 09:30 is 39.58% of the way down the day.
    expect(parseFloat(block.style.top)).toBeCloseTo(39.58, 1);
    expect(text('.banner-cell .event')).toContain('Term ends');
    expect((ranges[0].to.getTime() - ranges[0].from.getTime()) / 86400000).toBeCloseTo(7, 0);
  });

  it('draws a single day and lists upcoming days in the agenda', async () => {
    await show('day');
    expect(page.querySelectorAll('.column').length).toBe(1);
    TestBed.resetTestingModule();
    await show('agenda');
    const first = page.querySelector('.agenda-day') as HTMLElement;
    expect(first.classList.contains('today')).toBe(true);
    const rows = Array.from(first.querySelectorAll('.agenda-event')).map((row) => row.textContent?.replace(/\s+/g, ' ').trim());
    expect(rows[0]).toContain('All day Term ends');
    expect(rows[1]).toContain('Dentist · High Street');
  });

  it('switches display and moves through time, asking for the new period each time', async () => {
    await show('month');
    button('Week').click();
    await fixture.whenStable();
    expect(page.querySelectorAll('.column').length).toBe(7);
    expect(localStorage.getItem('hearth.calendar.display')).toBe('week');
    const before = ranges.at(-1)!;
    (page.querySelector('[aria-label="Later"]') as HTMLButtonElement).click();
    await fixture.whenStable();
    expect((ranges.at(-1)!.from.getTime() - before.from.getTime()) / 86400000).toBeCloseTo(7, 0);
    button('Today').click();
    await fixture.whenStable();
    expect(ranges.at(-1)!.from.getTime()).toBe(before.from.getTime());
  });

  it('filters by the legend', async () => {
    await show('agenda');
    expect(text('.legend .chip')).toEqual(['Olivia', 'School']);
    button('School').click();
    await fixture.whenStable();
    expect(page.textContent).not.toContain('Term ends');
    expect(page.textContent).toContain('Dentist');
    expect(button('School').getAttribute('aria-pressed')).toBe('false');
    button('School').click();
    await fixture.whenStable();
    expect(page.textContent).toContain('Term ends');
  });

  it('groups the legend by person when colouring by person', async () => {
    await show('agenda');
    ref.setInput('calendars', [OWN, { ...SCHOOL, person: { profileId: 'p9', name: 'Kid', colour: '#8a4fb0' } }]);
    ref.setInput('colourBy', 'PERSON');
    await fixture.whenStable();
    expect(text('.legend .chip')).toEqual(['Me', 'Kid']);
    const bar = page.querySelector('.agenda-event.read-only .bar') as HTMLElement;
    expect(bar.style.background).toContain('138, 79, 176');
  });

  it('reports the event tapped and where a new event was asked for', async () => {
    await show('agenda');
    (Array.from(page.querySelectorAll('.agenda-event')).find((row) => row.textContent?.includes('Dentist')) as HTMLElement).click();
    expect(opened.map((occurrence) => occurrence.id)).toEqual(['dentist']);
    button('New event').click();
    expect(created.length).toBe(1);
    expect(created[0].allDay).toBe(false);
  });

  it('does not offer creating when no calendar can be changed', async () => {
    await show('agenda');
    ref.setInput('canCreate', false);
    await fixture.whenStable();
    expect(button('New event')).toBeUndefined();
  });
});
