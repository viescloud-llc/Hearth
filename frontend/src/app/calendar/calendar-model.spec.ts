import { AvailableCalendar } from '../api/models/available-calendar';
import { Occurrence } from '../api/models/occurrence';
import {
  agenda,
  eventsOnDay,
  layoutDay,
  legend,
  monthGrid,
  rangeFor,
  step,
  timeLabel,
  toCalendarEvent,
  toIsoDate,
} from './calendar-model';

const OWN: AvailableCalendar = { id: 'c1', name: 'Olivia', colour: '#16a765', level: 'WRITE', own: true };
const SHARED: AvailableCalendar = {
  id: 'c2', name: 'School', colour: '#4285f4', level: 'READ', own: false, householdId: 'h1', householdName: 'Home',
  person: { profileId: 'p9', name: 'Kid', colour: '#8a4fb0' },
};
const CALENDARS = new Map([OWN, SHARED].map((calendar) => [calendar.id, calendar]));

function timed(id: string, start: Date, end: Date, calendarId = 'c1'): Occurrence {
  return {
    id, calendarId, calendarIds: [calendarId], summary: id, allDay: false, recurring: false, tentative: false,
    canWrite: calendarId === 'c1', startAt: start.toISOString(), endAt: end.toISOString(),
  };
}

function allDay(id: string, startDate: string, endDate: string): Occurrence {
  return { id, calendarId: 'c1', calendarIds: ['c1'], summary: id, allDay: true, recurring: false, tentative: false, canWrite: true, startDate, endDate };
}

const at = (day: number, hour: number, minute = 0) => new Date(2026, 11, day, hour, minute);
const event = (occurrence: Occurrence) => toCalendarEvent(occurrence, CALENDARS, 'CALENDAR');

describe('calendar model', () => {
  it('lays a month out as six weeks starting on Monday', () => {
    const grid = monthGrid(new Date(2026, 11, 14));
    expect(grid.length).toBe(6);
    expect(grid.every((week) => week.length === 7 && week[0].getDay() === 1)).toBe(true);
    // 1 December 2026 is a Tuesday, so the grid opens on Monday 30 November.
    expect(toIsoDate(grid[0][0])).toBe('2026-11-30');
    expect(toIsoDate(grid[5][6])).toBe('2027-01-10');
  });

  it('asks for exactly the period each display shows', () => {
    const date = new Date(2026, 11, 16, 15, 30);
    const iso = (range: { from: Date; to: Date }) => `${toIsoDate(range.from)}..${toIsoDate(range.to)}`;
    expect(iso(rangeFor('month', date))).toBe('2026-11-30..2027-01-11');
    expect(iso(rangeFor('week', date))).toBe('2026-12-14..2026-12-21');
    expect(iso(rangeFor('day', date))).toBe('2026-12-16..2026-12-17');
    expect(iso(rangeFor('agenda', date))).toBe('2026-12-16..2027-01-15');
  });

  it('steps by one screenful', () => {
    const date = new Date(2026, 11, 31);
    expect(toIsoDate(step('month', date, 1))).toBe('2027-01-01');
    expect(toIsoDate(step('month', date, -1))).toBe('2026-11-01');
    expect(toIsoDate(step('week', date, 1))).toBe('2027-01-07');
    expect(toIsoDate(step('day', date, -1))).toBe('2026-12-30');
  });

  it('treats an all-day event as covering whole local days, the end date being the day after', () => {
    const holiday = event(allDay('holiday', '2026-12-24', '2026-12-27'));
    const days = [23, 24, 25, 26, 27].map((day) => eventsOnDay([holiday], at(day, 12)).length);
    expect(days).toEqual([0, 1, 1, 1, 0]);
    expect(holiday.title).toBe('holiday');
  });

  it('puts a timed event on each day it touches, but not on the day it ends at midnight', () => {
    const overnight = event(timed('party', at(19, 20), at(20, 2)));
    const untilMidnight = event(timed('film', at(19, 21), at(20, 0)));
    expect(eventsOnDay([overnight, untilMidnight], at(19, 0)).map((e) => e.title)).toEqual(['party', 'film']);
    expect(eventsOnDay([overnight, untilMidnight], at(20, 0)).map((e) => e.title)).toEqual(['party']);
    expect(timeLabel(overnight, at(19, 0), 'en-GB')).toBe('from 20:00');
    expect(timeLabel(overnight, at(20, 0), 'en-GB')).toBe('until 02:00');
    expect(timeLabel(untilMidnight, at(19, 0), 'en-GB')).toBe('21:00 – 00:00');
  });

  it('orders a day with all-day events first, then by start time', () => {
    const events = [timed('lunch', at(14, 12), at(14, 13)), allDay('birthday', '2026-12-14', '2026-12-15'), timed('run', at(14, 7), at(14, 8))].map(event);
    expect(eventsOnDay(events, at(14, 0)).map((e) => e.title)).toEqual(['birthday', 'run', 'lunch']);
  });

  it('gives overlapping events a share of the width and others all of it', () => {
    const events = [
      timed('a', at(14, 9), at(14, 11)),
      timed('b', at(14, 10), at(14, 12)),
      timed('c', at(14, 11), at(14, 12)),
      timed('alone', at(14, 15), at(14, 16)),
      allDay('banner', '2026-12-14', '2026-12-15'),
    ].map(event);
    const placed = Object.fromEntries(layoutDay(events, at(14, 0)).map((p) => [p.event.title, p]));
    expect(Object.keys(placed).sort()).toEqual(['a', 'alone', 'b', 'c']);
    // a and b overlap; c starts when a ends, so it reuses a's column beside b.
    expect([placed['a'].left, placed['a'].width]).toEqual([0, 50]);
    expect([placed['b'].left, placed['b'].width]).toEqual([50, 50]);
    expect([placed['c'].left, placed['c'].width]).toEqual([0, 50]);
    expect([placed['alone'].left, placed['alone'].width]).toEqual([0, 100]);
    // 09:00 is 37.5% down the day; two hours are a twelfth of it.
    expect(placed['a'].top).toBeCloseTo(37.5);
    expect(placed['a'].height).toBeCloseTo(100 / 12);
  });

  it('draws very short events tall enough to read', () => {
    const [placed] = layoutDay([event(timed('ping', at(14, 9), at(14, 9, 5)))], at(14, 0));
    expect(placed.height).toBeCloseTo((30 / 1440) * 100);
  });

  it('lists only days that have something in the agenda', () => {
    const events = [timed('one', at(14, 9), at(14, 10)), timed('two', at(17, 9), at(17, 10))].map(event);
    expect(agenda(events, at(13, 0), 7).map((group) => toIsoDate(group.day))).toEqual(['2026-12-14', '2026-12-17']);
  });

  it('colours and groups by calendar or by person', () => {
    const school = timed('term', at(18, 9), at(18, 10), 'c2');
    expect(toCalendarEvent(school, CALENDARS, 'CALENDAR')).toMatchObject({ colour: '#4285f4', groupKey: 'calendar:c2', readOnly: true });
    expect(toCalendarEvent(school, CALENDARS, 'PERSON')).toMatchObject({ colour: '#8a4fb0', groupKey: 'person:p9' });
    expect(legend([OWN, SHARED], 'CALENDAR').map((entry) => entry.label)).toEqual(['Olivia', 'School']);
    expect(legend([OWN, SHARED], 'PERSON').map((entry) => entry.label)).toEqual(['Me', 'Kid']);
  });
});
