import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { provideApiConfiguration } from '../api/api-configuration';
import { Occurrence } from '../api/models/occurrence';
import { ViewConfiguration } from '../api/models/view-configuration';
import { ViewUpdate } from '../api/models/view-update';
import { CalendarBoard, ViewSource } from './calendar-board';

const VIEW: ViewConfiguration = {
  id: 'v1', layout: 'standard', theme: 'hearth', colourBy: 'CALENDAR',
  calendars: [
    { shown: true, calendar: { id: 'c1', name: 'Olivia', colour: '#16a765', level: 'WRITE', own: true } },
    { shown: true, calendar: { id: 'c2', name: 'School', colour: '#4285f4', level: 'READ', own: true } },
    { shown: false, calendar: { id: 'c3', name: 'Max', level: 'READ', own: false, householdName: 'Home', person: { profileId: 'p2', name: 'Max', colour: '#2e7d4f' } } },
  ],
};

const now = new Date();
const EVENT: Occurrence = {
  id: 'dentist', calendarId: 'c1', calendarIds: ['c1'], summary: 'Dentist', allDay: false, recurring: false, tentative: false, canWrite: true,
  startAt: new Date(now.getFullYear(), now.getMonth(), now.getDate(), 9).toISOString(),
  endAt: new Date(now.getFullYear(), now.getMonth(), now.getDate(), 10).toISOString(),
};

describe('CalendarBoard', () => {
  let fixture: ComponentFixture<CalendarBoard>;
  let page: HTMLElement;
  let updates: ViewUpdate[];
  let eventLoads: number;

  const tick = () => new Promise((resolve) => setTimeout(resolve));

  async function show(view: ViewConfiguration, overrides: Partial<ViewSource> = {}) {
    localStorage.setItem('hearth.calendar.display', 'agenda');
    updates = [];
    eventLoads = 0;
    let current = view;
    const source: ViewSource = {
      title: 'My calendar',
      canConfigure: true,
      canEdit: true,
      load: async () => current,
      update: async (change) => {
        updates.push(change);
        current = {
          ...current,
          colourBy: change.colourBy ?? current.colourBy,
          calendars: current.calendars.map((entry) => ({ ...entry, shown: change.shown?.[entry.calendar.id] ?? entry.shown })),
        };
        return current;
      },
      events: async () => {
        eventLoads++;
        return [EVENT];
      },
      ...overrides,
    };
    TestBed.configureTestingModule({
      imports: [CalendarBoard],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    fixture = TestBed.createComponent(CalendarBoard);
    fixture.componentRef.setInput('source', source);
    await settle();
    page = fixture.nativeElement as HTMLElement;
  }

  async function settle() {
    for (let round = 0; round < 4; round++) {
      await tick();
      await fixture.whenStable();
    }
  }

  afterEach(() => localStorage.clear());

  it('applies the stored layout and theme and shows the selected calendars', async () => {
    await show(VIEW);
    expect((fixture.nativeElement as HTMLElement).classList.contains('layout-standard')).toBe(true);
    expect(document.documentElement.dataset['theme']).toBe('hearth');
    expect(page.querySelector('h1')?.textContent).toBe('My calendar');
    expect(page.textContent).toContain('Dentist');
    // Only shown calendars reach the legend; all of them are offered in the panel, grouped by origin.
    expect(Array.from(page.querySelectorAll('.legend .chip')).map((chip) => chip.textContent?.trim())).toEqual(['Olivia', 'School']);
    expect(Array.from(page.querySelectorAll('.settings legend')).map((legend) => legend.textContent)).toEqual(['Mine', 'Home']);
    const picks = Array.from(page.querySelectorAll('.pick')).map((pick) => `${pick.textContent?.replace(/\s+/g, ' ').trim()}=${(pick.querySelector('input') as HTMLInputElement).checked}`);
    expect(picks).toEqual(['Olivia=true', 'School · view only=true', 'Max · Max · view only=false']);
  });

  it('stores a change of calendar selection and reloads the events', async () => {
    await show(VIEW);
    const before = eventLoads;
    const max = page.querySelectorAll('.pick input')[2] as HTMLInputElement;
    max.checked = true;
    max.dispatchEvent(new Event('change'));
    await settle();
    expect(updates).toEqual([{ shown: { c3: true } }]);
    expect(eventLoads).toBeGreaterThan(before);
    expect(Array.from(page.querySelectorAll('.legend .chip')).map((chip) => chip.textContent?.trim())).toEqual(['Olivia', 'School', 'Max']);
  });

  it('stores the colouring rule', async () => {
    await show(VIEW);
    const select = page.querySelector('.settings select') as HTMLSelectElement;
    select.value = 'PERSON';
    select.dispatchEvent(new Event('change'));
    await settle();
    expect(updates).toEqual([{ colourBy: 'PERSON' }]);
  });

  it('opens an event when it is tapped and offers new events only with a calendar that can be changed', async () => {
    await show(VIEW);
    (page.querySelector('.agenda-event') as HTMLElement).click();
    await settle();
    expect(page.querySelector('app-event-dialog h2')?.textContent).toBe('Dentist');
    TestBed.resetTestingModule();
    await show({ ...VIEW, calendars: VIEW.calendars.slice(1) });
    expect(Array.from(page.querySelectorAll('button')).some((b) => b.textContent?.trim() === 'New event')).toBe(false);
  });

  it('points someone with no calendars to connecting one, and hides settings from those who may not change them', async () => {
    await show({ ...VIEW, calendars: [] });
    expect(page.querySelector('.settings')?.textContent).toContain('Connect a Google account');
    TestBed.resetTestingModule();
    await show(VIEW, { canConfigure: false });
    expect(page.querySelector('.settings')).toBeNull();
  });

  it('says so when the events cannot be loaded', async () => {
    await show(VIEW, { events: async () => Promise.reject(new Error('offline')) });
    expect(page.querySelector('[role=alert]')?.textContent).toContain('Something went wrong');
  });
});
