import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { AvailableCalendar } from '../api/models/available-calendar';
import { EventInput } from '../api/models/event-input';
import { Occurrence } from '../api/models/occurrence';
import { problemMessage, problemOf } from '../core/problem';
import { WhenPipe } from '../core/when.pipe';
import { addDays, parseLocalDate, startOfDay, toIsoDate, toIsoTime } from './calendar-model';
import { EventWriter, UserEventWriter } from './event-writer';

/** What the dialog was opened for. */
export type DialogRequest = { kind: 'show'; occurrence: Occurrence } | { kind: 'create'; date: Date; allDay: boolean };

type Step = 'show' | 'edit' | 'confirm-delete';
type Scope = 'THIS' | 'ALL';

const REPEATS = [
  { id: 'NONE', label: 'Does not repeat' },
  { id: 'DAILY', label: 'Every day' },
  { id: 'WEEKLY', label: 'Every week' },
  { id: 'MONTHLY', label: 'Every month' },
  { id: 'YEARLY', label: 'Every year' },
] as const;

/**
 * Shows one event and, where the viewer may change it, edits or deletes it; also creates new
 * events. Changes go to the server, which writes them to the provider first.
 */
@Component({
  selector: 'app-event-dialog',
  imports: [FormsModule, NgTemplateOutlet, WhenPipe],
  templateUrl: './event-dialog.html',
  styleUrl: './event-dialog.scss',
})
export class EventDialog {
  readonly request = input.required<DialogRequest>();
  /** Every calendar in the view, to name the one an event is in. */
  readonly calendars = input<AvailableCalendar[]>([]);
  /** Calendars a new event may go into. */
  readonly writable = input<AvailableCalendar[]>([]);
  /** Preselected for new events when it is among the writable calendars. */
  readonly defaultCalendarId = input<string>();
  /** How changes are sent; by default as the signed-in user. */
  readonly writer = input<EventWriter>();
  /** Touch entry: days, times and lengths are picked from large buttons instead of typed. */
  readonly touch = input(false);
  /** Titles offered as one-tap choices in touch entry. */
  readonly suggestions = input<string[]>([]);

  /** Emits whether anything changed (or was found to have changed elsewhere), so the caller reloads. */
  readonly closed = output<boolean>();

  private readonly userWriter = inject(UserEventWriter);

  protected readonly repeats = REPEATS;
  protected readonly step = signal<Step>('show');
  protected readonly problem = signal<string | null>(null);
  protected readonly busy = signal(false);
  /** Set when the server said the event changed or vanished; the screen behind is out of date. */
  private stale = false;

  protected readonly occurrence = computed(() => {
    const request = this.request();
    return request.kind === 'show' ? request.occurrence : null;
  });

  protected readonly calendarNames = computed(() => {
    const occurrence = this.occurrence();
    const names = new Map(this.calendars().map((calendar) => [calendar.id, calendar.name]));
    return (occurrence?.calendarIds ?? []).map((id) => names.get(id)).filter((name) => !!name).join(', ');
  });

  // The form. Dates and times are the strings the native pickers use.
  protected summary = '';
  protected location = '';
  protected description = '';
  protected allDay = false;
  protected startDate = '';
  protected startTime = '';
  /** For an all-day event this is its last day, as people think of it, not the day after. */
  protected endDate = '';
  protected endTime = '';
  protected calendarId = '';
  protected repeat: (typeof REPEATS)[number]['id'] = 'NONE';
  /** For an occurrence of a repeating event: change or delete just it, or all of them. */
  protected scope: Scope = 'THIS';

  constructor() {
    effect(() => {
      const request = this.request();
      this.problem.set(null);
      this.stale = false;
      this.scope = 'THIS';
      if (request.kind === 'create') {
        this.fillForNew(request.date, request.allDay);
        this.step.set('edit');
      } else {
        this.fillFrom(request.occurrence);
        this.step.set('show');
      }
    });
  }

  protected close(): void {
    this.closed.emit(this.stale);
  }

  protected edit(): void {
    this.problem.set(null);
    this.step.set('edit');
  }

  protected async save(): Promise<void> {
    const body = this.input();
    if (!body) {
      return;
    }
    const occurrence = this.occurrence();
    await this.send(async () => {
      if (occurrence) {
        await this.send_().update(occurrence.calendarId, occurrence.id, occurrence.recurring ? this.scope : 'THIS', {
          ...body,
          etag: occurrence.etag,
        });
      } else {
        await this.send_().create(this.calendarId, { ...body, repeat: this.repeat });
      }
    });
  }

  protected async remove(): Promise<void> {
    const occurrence = this.occurrence();
    if (!occurrence) {
      return;
    }
    await this.send(async () => {
      await this.send_().remove(occurrence.calendarId, occurrence.id, occurrence.recurring ? this.scope : 'THIS', occurrence.etag);
    });
  }

  private send_(): EventWriter {
    return this.writer() ?? this.userWriter;
  }

  // ---- Touch entry: everything below only rearranges the same form fields.

  protected readonly hours = [6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22];
  protected readonly minutes = ['00', '15', '30', '45'];
  protected readonly lengths = [
    { minutes: 30, label: '30 min' },
    { minutes: 60, label: '1 hour' },
    { minutes: 90, label: '1½ hours' },
    { minutes: 120, label: '2 hours' },
    { minutes: 180, label: '3 hours' },
  ];
  protected readonly dayCounts = [
    { days: 1, label: '1 day' },
    { days: 2, label: '2 days' },
    { days: 3, label: '3 days' },
    { days: 7, label: '1 week' },
  ];

  /** Today, tomorrow and the days after, plus the event's own day when it lies elsewhere. */
  protected dayChoices(): { iso: string; label: string }[] {
    const today = startOfDay(new Date());
    const weekday = new Intl.DateTimeFormat(undefined, { weekday: 'short', day: 'numeric' });
    const choices = Array.from({ length: 7 }, (_, offset) => {
      const day = addDays(today, offset);
      return { iso: toIsoDate(day), label: offset === 0 ? 'Today' : offset === 1 ? 'Tomorrow' : weekday.format(day) };
    });
    if (this.startDate && !choices.some((choice) => choice.iso === this.startDate)) {
      const other = new Intl.DateTimeFormat(undefined, { weekday: 'short', day: 'numeric', month: 'short' });
      choices.unshift({ iso: this.startDate, label: other.format(parseLocalDate(this.startDate)) });
    }
    return choices;
  }

  protected startHour(): number {
    return Number(this.startTime.slice(0, 2));
  }

  protected startMinute(): string {
    return this.startTime.slice(3, 5);
  }

  protected pickHour(hour: number): void {
    this.setStart(this.startDate, `${String(hour).padStart(2, '0')}:${this.startMinute() || '00'}`);
  }

  protected pickMinute(minute: string): void {
    this.setStart(this.startDate, `${this.startTime.slice(0, 2) || '09'}:${minute}`);
  }

  /** The event's length in minutes, for a timed event. */
  protected lengthMinutes(): number {
    const start = new Date(`${this.startDate}T${this.startTime}`).getTime();
    const end = new Date(`${this.endDate}T${this.endTime}`).getTime();
    return Math.round((end - start) / 60000);
  }

  protected pickLength(minutes: number): void {
    const end = new Date(new Date(`${this.startDate}T${this.startTime}`).getTime() + minutes * 60000);
    this.endDate = toIsoDate(end);
    this.endTime = toIsoTime(end);
  }

  /** How many days an all-day event covers. */
  protected dayCount(): number {
    return Math.round((parseLocalDate(this.endDate).getTime() - parseLocalDate(this.startDate).getTime()) / 86400000) + 1;
  }

  protected pickDayCount(days: number): void {
    this.endDate = toIsoDate(addDays(parseLocalDate(this.startDate), days - 1));
  }

  protected setAllDay(allDay: boolean): void {
    if (allDay && !this.allDay) {
      this.endDate = this.startDate;
    } else if (!allDay && this.allDay) {
      this.pickLength(60);
    }
    this.allDay = allDay;
  }

  /** Runs a change; on success closes and asks for a reload, on failure explains. */
  private async send(change: () => Promise<void>): Promise<void> {
    this.busy.set(true);
    this.problem.set(null);
    try {
      await change();
      this.closed.emit(true);
    } catch (error) {
      this.problem.set(problemMessage(error));
      const code = problemOf(error).code;
      if (code === 'event-changed' || code === 'no-such-event') {
        // What is on screen is no longer what the calendar holds: nothing more can be done here.
        this.stale = true;
        this.step.set('show');
      }
    } finally {
      this.busy.set(false);
    }
  }

  /** The form as the API wants it, or nothing (with a message) when it is not valid. */
  private input(): EventInput | null {
    if (!this.occurrence() && !this.calendarId) {
      this.problem.set('Choose a calendar for the event.');
      return null;
    }
    const base = { summary: this.summary.trim(), location: this.location.trim(), description: this.description.trim() };
    if (this.allDay) {
      if (!this.startDate || !this.endDate || this.endDate < this.startDate) {
        this.problem.set('The last day cannot be before the first day.');
        return null;
      }
      // The API counts an all-day event up to, not including, its end date.
      return { ...base, allDay: true, startDate: this.startDate, endDate: toIsoDate(addDays(parseLocalDate(this.endDate), 1)) };
    }
    const start = `${this.startDate}T${this.startTime}`;
    const end = `${this.endDate}T${this.endTime}`;
    if (!this.startDate || !this.startTime || !this.endDate || !this.endTime || end <= start) {
      this.problem.set('The event must end after it starts.');
      return null;
    }
    return { ...base, allDay: false, start, end, timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone };
  }

  private fillForNew(date: Date, allDay: boolean): void {
    this.summary = this.location = this.description = '';
    this.allDay = allDay;
    this.startDate = this.endDate = toIsoDate(date);
    this.startTime = toIsoTime(date);
    const end = new Date(date.getTime() + 60 * 60 * 1000);
    // An event starting at 23:00 ends the next day.
    this.endDate = allDay ? this.startDate : toIsoDate(end);
    this.endTime = toIsoTime(end);
    this.repeat = 'NONE';
    const writable = this.writable();
    const preferred = this.defaultCalendarId();
    this.calendarId = writable.some((calendar) => calendar.id === preferred) ? preferred! : (writable[0]?.id ?? '');
  }

  private fillFrom(occurrence: Occurrence): void {
    this.summary = occurrence.summary ?? '';
    this.location = occurrence.location ?? '';
    this.description = occurrence.description ?? '';
    this.allDay = occurrence.allDay;
    if (occurrence.allDay) {
      this.startDate = occurrence.startDate!;
      this.endDate = toIsoDate(addDays(parseLocalDate(occurrence.endDate!), -1));
      this.startTime = '09:00';
      this.endTime = '10:00';
    } else {
      const start = new Date(occurrence.startAt!);
      const end = new Date(occurrence.endAt!);
      this.startDate = toIsoDate(start);
      this.startTime = toIsoTime(start);
      this.endDate = toIsoDate(end);
      this.endTime = toIsoTime(end);
    }
  }

  /** Moves the start and carries the end along, so the event keeps its length. */
  protected setStart(date: string, time: string): void {
    const before = new Date(`${this.startDate}T${this.startTime}`).getTime();
    const end = new Date(`${this.endDate}T${this.endTime}`).getTime();
    const dayShift = parseLocalDate(date || this.startDate).getTime() - parseLocalDate(this.startDate || date).getTime();
    this.startDate = date;
    this.startTime = time;
    if (this.allDay) {
      if (this.endDate && date && !Number.isNaN(dayShift)) {
        this.endDate = toIsoDate(new Date(parseLocalDate(this.endDate).getTime() + dayShift + 12 * 60 * 60 * 1000));
      }
      return;
    }
    const now = new Date(`${date}T${time}`).getTime();
    if ([before, end, now].some(Number.isNaN)) {
      return;
    }
    const moved = new Date(now + Math.max(end - before, 15 * 60 * 1000));
    this.endDate = toIsoDate(moved);
    this.endTime = toIsoTime(moved);
  }

  protected lastDay(occurrence: Occurrence): Date {
    return addDays(parseLocalDate(occurrence.endDate!), -1);
  }

  protected firstDay(occurrence: Occurrence): Date {
    return parseLocalDate(occurrence.startDate!);
  }

  protected oneDay(occurrence: Occurrence): boolean {
    return occurrence.allDay
      ? this.firstDay(occurrence).getTime() === this.lastDay(occurrence).getTime()
      : toIsoDate(new Date(occurrence.startAt!)) === toIsoDate(new Date(occurrence.endAt!));
  }
}
