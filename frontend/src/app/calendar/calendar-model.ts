import { AvailableCalendar } from '../api/models/available-calendar';
import { Occurrence } from '../api/models/occurrence';

/**
 * The calendar's own picture of time, independent of how it is drawn. Everything here is plain
 * functions over dates, in the viewer's local time zone.
 */

export type Display = 'month' | 'week' | 'day' | 'agenda';
export type ColourBy = 'CALENDAR' | 'PERSON';

export const DAY_MS = 24 * 60 * 60 * 1000;

/** Used when neither the calendar nor a person supplies a colour. */
export const FALLBACK_COLOUR = '#6f655c';

/** An occurrence prepared for display. */
export interface CalendarEvent {
  occurrence: Occurrence;
  title: string;
  /** Local start. For an all-day event, midnight at the start of its first day. */
  start: Date;
  /** Local end, exclusive. For an all-day event, midnight after its last day. */
  end: Date;
  allDay: boolean;
  colour: string;
  /** What the legend groups and filters by: a calendar or a person. */
  groupKey: string;
  readOnly: boolean;
}

/** One entry of the legend. */
export interface LegendEntry {
  key: string;
  label: string;
  colour: string;
}

export function parseLocalDate(iso: string): Date {
  const [year, month, day] = iso.split('-').map(Number);
  return new Date(year, month - 1, day);
}

export function toIsoDate(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export function toIsoTime(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function startOfDay(date: Date): Date {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate());
}

/** Calendar-day arithmetic that stays on midnight across daylight-saving changes. */
export function addDays(date: Date, days: number): Date {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate() + days, date.getHours(), date.getMinutes());
}

export function addMonths(date: Date, months: number): Date {
  return new Date(date.getFullYear(), date.getMonth() + months, 1);
}

/** Weeks start on Monday. */
export function startOfWeek(date: Date): Date {
  const day = startOfDay(date);
  return addDays(day, -((day.getDay() + 6) % 7));
}

export function sameDay(a: Date, b: Date): boolean {
  return a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
}

/** The six weeks shown for a month: from the Monday on or before the 1st. */
export function monthGrid(date: Date): Date[][] {
  const first = startOfWeek(new Date(date.getFullYear(), date.getMonth(), 1));
  return Array.from({ length: 6 }, (_, week) => Array.from({ length: 7 }, (_, day) => addDays(first, week * 7 + day)));
}

export function weekDays(date: Date): Date[] {
  const first = startOfWeek(date);
  return Array.from({ length: 7 }, (_, day) => addDays(first, day));
}

/** How many days ahead the agenda lists. */
export const AGENDA_DAYS = 30;

/** The period a display needs events for, as [from, to). */
export function rangeFor(display: Display, date: Date): { from: Date; to: Date } {
  switch (display) {
    case 'month': {
      const grid = monthGrid(date);
      return { from: grid[0][0], to: addDays(grid[5][6], 1) };
    }
    case 'week':
      return { from: startOfWeek(date), to: addDays(startOfWeek(date), 7) };
    case 'day':
      return { from: startOfDay(date), to: addDays(startOfDay(date), 1) };
    case 'agenda':
      return { from: startOfDay(date), to: addDays(startOfDay(date), AGENDA_DAYS) };
  }
}

/** Moves a display forwards or backwards by one screenful. */
export function step(display: Display, date: Date, direction: 1 | -1): Date {
  switch (display) {
    case 'month':
      return addMonths(date, direction);
    case 'week':
      return addDays(date, 7 * direction);
    case 'day':
      return addDays(date, direction);
    case 'agenda':
      return addDays(date, AGENDA_DAYS * direction);
  }
}

/** The group an event belongs to under the current colouring rule, with its label and colour. */
export function legendEntryFor(calendar: AvailableCalendar | undefined, colourBy: ColourBy): LegendEntry {
  if (!calendar) {
    return { key: 'unknown', label: 'Other', colour: FALLBACK_COLOUR };
  }
  if (colourBy === 'PERSON') {
    if (calendar.person) {
      return { key: 'person:' + calendar.person.profileId, label: calendar.person.name, colour: calendar.person.colour };
    }
    if (calendar.own) {
      return { key: 'person:me', label: 'Me', colour: 'var(--hearth-color-accent)' };
    }
    return { key: 'person:household', label: calendar.householdName ?? 'Household', colour: FALLBACK_COLOUR };
  }
  return { key: 'calendar:' + calendar.id, label: calendar.name, colour: calendar.colour ?? FALLBACK_COLOUR };
}

/** The legend for a set of calendars: one entry per calendar, or per person. */
export function legend(calendars: AvailableCalendar[], colourBy: ColourBy): LegendEntry[] {
  const entries = new Map<string, LegendEntry>();
  for (const calendar of calendars) {
    const entry = legendEntryFor(calendar, colourBy);
    if (!entries.has(entry.key)) {
      entries.set(entry.key, entry);
    }
  }
  return [...entries.values()];
}

export function toCalendarEvent(
  occurrence: Occurrence,
  calendars: Map<string, AvailableCalendar>,
  colourBy: ColourBy,
): CalendarEvent {
  const entry = legendEntryFor(calendars.get(occurrence.calendarId), colourBy);
  const start = occurrence.allDay ? parseLocalDate(occurrence.startDate!) : new Date(occurrence.startAt!);
  const end = occurrence.allDay ? parseLocalDate(occurrence.endDate!) : new Date(occurrence.endAt!);
  return {
    occurrence,
    title: occurrence.summary?.trim() || '(No title)',
    start,
    end,
    allDay: occurrence.allDay,
    colour: entry.colour,
    groupKey: entry.key,
    readOnly: !occurrence.canWrite,
  };
}

/** Whether any part of the event falls on the day. */
export function onDay(event: CalendarEvent, day: Date): boolean {
  const from = startOfDay(day);
  const to = addDays(from, 1);
  // A timed event ending exactly at midnight does not spill into the next day.
  return event.start < to && (event.end > from || event.start.getTime() === from.getTime());
}

/** The day's events in display order: all-day first, then by start. */
export function eventsOnDay(events: CalendarEvent[], day: Date): CalendarEvent[] {
  return events
    .filter((event) => onDay(event, day))
    .sort((a, b) => Number(b.allDay) - Number(a.allDay) || a.start.getTime() - b.start.getTime() || a.title.localeCompare(b.title));
}

/** Shown in the all-day strip of a day: all-day events and timed events spanning the whole day. */
export function isBanner(event: CalendarEvent, day: Date): boolean {
  const from = startOfDay(day);
  return event.allDay || (event.start <= from && event.end >= addDays(from, 1));
}

/** A timed event placed in a day column, in percentages of the column. */
export interface PlacedEvent {
  event: CalendarEvent;
  top: number;
  height: number;
  left: number;
  width: number;
}

/** Events shorter than this are drawn as if they lasted this long, so they stay readable and tappable. */
const MIN_BLOCK_MINUTES = 30;

/**
 * Lays out a day's timed events as blocks. Events that overlap share the width side by side;
 * events that do not overlap anything use the full width.
 */
export function layoutDay(events: CalendarEvent[], day: Date): PlacedEvent[] {
  const from = startOfDay(day).getTime();
  const dayMinutes = 24 * 60;
  const blocks = events
    .filter((event) => onDay(event, day) && !isBanner(event, day))
    .map((event) => {
      const startMinute = Math.max(0, (event.start.getTime() - from) / 60000);
      const endMinute = Math.min(dayMinutes, (event.end.getTime() - from) / 60000);
      return { event, startMinute, endMinute: Math.max(endMinute, Math.min(dayMinutes, startMinute + MIN_BLOCK_MINUTES)) };
    })
    .sort((a, b) => a.startMinute - b.startMinute || b.endMinute - a.endMinute);

  const placed: PlacedEvent[] = [];
  let cluster: { block: (typeof blocks)[number]; column: number }[] = [];
  let clusterEnd = -1;
  const flush = () => {
    const columns = Math.max(0, ...cluster.map((item) => item.column + 1));
    for (const { block, column } of cluster) {
      placed.push({
        event: block.event,
        top: (block.startMinute / dayMinutes) * 100,
        height: ((block.endMinute - block.startMinute) / dayMinutes) * 100,
        left: (column / columns) * 100,
        width: 100 / columns,
      });
    }
    cluster = [];
  };
  for (const block of blocks) {
    if (block.startMinute >= clusterEnd) {
      flush();
      clusterEnd = -1;
    }
    // The first column whose last event has already ended.
    const columnEnds: number[] = [];
    for (const item of cluster) {
      columnEnds[item.column] = Math.max(columnEnds[item.column] ?? 0, item.block.endMinute);
    }
    let column = columnEnds.findIndex((end) => end <= block.startMinute);
    if (column === -1) {
      column = columnEnds.length;
    }
    cluster.push({ block, column });
    clusterEnd = Math.max(clusterEnd, block.endMinute);
  }
  flush();
  return placed;
}

/** The agenda: each day that has events, in order, with its events. */
export function agenda(events: CalendarEvent[], from: Date, days: number): { day: Date; events: CalendarEvent[] }[] {
  const result: { day: Date; events: CalendarEvent[] }[] = [];
  for (let offset = 0; offset < days; offset++) {
    const day = addDays(startOfDay(from), offset);
    const onThatDay = eventsOnDay(events, day);
    if (onThatDay.length > 0) {
      result.push({ day, events: onThatDay });
    }
  }
  return result;
}

/** "09:30 – 10:15", "All day", or for an event continuing from or into another day, just the part on this day. */
export function timeLabel(event: CalendarEvent, day: Date, locale?: string): string {
  if (isBanner(event, day)) {
    return 'All day';
  }
  const format = new Intl.DateTimeFormat(locale, { timeStyle: 'short' });
  const from = startOfDay(day);
  const startsToday = event.start >= from;
  const endsToday = event.end <= addDays(from, 1);
  if (startsToday && endsToday) {
    return `${format.format(event.start)} – ${format.format(event.end)}`;
  }
  return startsToday ? `from ${format.format(event.start)}` : `until ${format.format(event.end)}`;
}
