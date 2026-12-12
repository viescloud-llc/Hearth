import { Component, DestroyRef, ElementRef, computed, effect, inject, input, output, signal, viewChild } from '@angular/core';

import { AvailableCalendar } from '../api/models/available-calendar';
import { WhenPipe } from '../core/when.pipe';
import { Occurrence } from '../api/models/occurrence';
import {
  AGENDA_DAYS,
  CalendarEvent,
  ColourBy,
  Display,
  addDays,
  agenda,
  eventsOnDay,
  isBanner,
  layoutDay,
  legend,
  monthGrid,
  rangeFor,
  sameDay,
  startOfDay,
  step,
  timeLabel,
  toCalendarEvent,
  weekDays,
} from './calendar-model';

const DISPLAYS: { id: Display; label: string }[] = [
  { id: 'month', label: 'Month' },
  { id: 'week', label: 'Week' },
  { id: 'day', label: 'Day' },
  { id: 'agenda', label: 'Agenda' },
];

const STORED_DISPLAY = 'hearth.calendar.display';

/** How many events a month cell lists before summarising the rest. */
const MONTH_CELL_EVENTS = 3;

/**
 * The calendar widget: draws occurrences as a month, a week, a day or an agenda, coloured by
 * calendar or by person, with a legend that filters. It knows nothing about where events come
 * from; it asks for a period and reports what the person tapped.
 */
@Component({
  selector: 'app-calendar-widget',
  imports: [WhenPipe],
  templateUrl: './calendar-widget.html',
  styleUrl: './calendar-widget.scss',
})
export class CalendarWidget {
  readonly occurrences = input<Occurrence[]>([]);
  /** The calendars being shown, for names, colours and the legend. */
  readonly calendars = input<AvailableCalendar[]>([]);
  readonly colourBy = input<ColourBy>('CALENDAR');
  /** Whether to offer creating events. */
  readonly canCreate = input(false);
  readonly loading = input(false);
  /** Keep showing the current day as midnight passes, for a screen nobody tends. */
  readonly followToday = input(false);

  /** The period the current display needs, as [from, to). */
  readonly rangeChange = output<{ from: Date; to: Date }>();
  readonly openEvent = output<Occurrence>();
  readonly createAt = output<{ date: Date; allDay: boolean }>();

  protected readonly displays = DISPLAYS;
  protected readonly hours = Array.from({ length: 24 }, (_, hour) => hour);
  protected readonly maxCellEvents = MONTH_CELL_EVENTS;

  protected readonly display = signal<Display>(initialDisplay());
  protected readonly date = signal(startOfDay(new Date()));
  /** Legend entries the person switched off. */
  protected readonly hidden = signal<ReadonlySet<string>>(new Set());
  protected readonly today = signal(startOfDay(new Date()));

  private readonly grid = viewChild<ElementRef<HTMLElement>>('timeGrid');

  protected readonly legend = computed(() => legend(this.calendars(), this.colourBy()));

  protected readonly events = computed<CalendarEvent[]>(() => {
    const byId = new Map(this.calendars().map((calendar) => [calendar.id, calendar]));
    const hidden = this.hidden();
    return this.occurrences()
      .map((occurrence) => toCalendarEvent(occurrence, byId, this.colourBy()))
      .filter((event) => !hidden.has(event.groupKey));
  });

  protected readonly weeks = computed(() => monthGrid(this.date()));
  protected readonly columns = computed(() => (this.display() === 'day' ? [this.date()] : weekDays(this.date())));
  protected readonly agendaDays = computed(() => agenda(this.events(), this.date(), AGENDA_DAYS));

  protected readonly title = computed(() => {
    const date = this.date();
    const format = (options: Intl.DateTimeFormatOptions, value: Date) => new Intl.DateTimeFormat(undefined, options).format(value);
    switch (this.display()) {
      case 'month':
        return format({ month: 'long', year: 'numeric' }, date);
      case 'day':
        return format({ weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }, date);
      case 'week': {
        const days = weekDays(date);
        return `${format({ day: 'numeric', month: 'short' }, days[0])} – ${format({ day: 'numeric', month: 'short', year: 'numeric' }, days[6])}`;
      }
      case 'agenda':
        return `From ${format({ day: 'numeric', month: 'long', year: 'numeric' }, date)}`;
    }
  });

  constructor() {
    effect(() => this.rangeChange.emit(rangeFor(this.display(), this.date())));
    // Notice when the day changes: "today" moves, and a screen that follows it moves along.
    const clock = setInterval(() => {
      const now = startOfDay(new Date());
      if (now.getTime() !== this.today().getTime()) {
        const wasOnToday = this.date().getTime() === this.today().getTime();
        this.today.set(now);
        if (this.followToday() && wasOnToday) {
          this.date.set(now);
        }
      }
    }, 30_000);
    inject(DestroyRef).onDestroy(() => clearInterval(clock));
    // Open the time grid at the start of the working day rather than at midnight.
    effect(() => {
      const grid = this.grid()?.nativeElement;
      if (grid) {
        grid.scrollTop = (grid.scrollHeight / 24) * 6.75;
      }
    });
  }

  protected show(display: Display): void {
    this.display.set(display);
    try {
      localStorage.setItem(STORED_DISPLAY, display);
    } catch {
      // Remembering the choice is a convenience only.
    }
  }

  protected goToday(): void {
    this.today.set(startOfDay(new Date()));
    this.date.set(this.today());
  }

  protected move(direction: 1 | -1): void {
    this.date.set(step(this.display(), this.date(), direction));
  }

  protected openDay(day: Date): void {
    this.date.set(startOfDay(day));
    this.show('day');
  }

  protected toggle(key: string): void {
    const hidden = new Set(this.hidden());
    if (!hidden.delete(key)) {
      hidden.add(key);
    }
    this.hidden.set(hidden);
  }

  protected isToday(day: Date): boolean {
    return sameDay(day, this.today());
  }

  protected inMonth(day: Date): boolean {
    return day.getMonth() === this.date().getMonth();
  }

  protected dayEvents(day: Date): CalendarEvent[] {
    return eventsOnDay(this.events(), day);
  }

  protected banners(day: Date): CalendarEvent[] {
    return eventsOnDay(this.events(), day).filter((event) => isBanner(event, day));
  }

  protected placed(day: Date) {
    return layoutDay(this.events(), day);
  }

  protected timeLabel(event: CalendarEvent, day: Date): string {
    return timeLabel(event, day);
  }

  protected describe(event: CalendarEvent, day: Date): string {
    return `${event.title}, ${timeLabel(event, day)}${event.readOnly ? ', view only' : ''}`;
  }

  protected newEvent(): void {
    // On the day in view, at the next full hour; an all-day event from the month display.
    const now = new Date();
    const day = this.display() === 'month' && !this.inMonth(now) ? this.date() : this.display() === 'month' ? startOfDay(now) : this.date();
    const start = new Date(day.getFullYear(), day.getMonth(), day.getDate(), Math.min(now.getHours() + 1, 23));
    this.createAt.emit({ date: start, allDay: false });
  }

  /** A tap on an empty part of a day column creates an event at that hour. */
  protected tapColumn(day: Date, tap: MouseEvent): void {
    if (!this.canCreate() || tap.target !== tap.currentTarget) {
      return;
    }
    const column = tap.currentTarget as HTMLElement;
    const hour = Math.min(23, Math.max(0, Math.floor((tap.offsetY / column.clientHeight) * 24)));
    this.createAt.emit({ date: new Date(day.getFullYear(), day.getMonth(), day.getDate(), hour), allDay: false });
  }

  protected tapAllDay(day: Date, tap: MouseEvent): void {
    if (this.canCreate() && tap.target === tap.currentTarget) {
      this.createAt.emit({ date: startOfDay(day), allDay: true });
    }
  }

  protected nextDay(day: Date): Date {
    return addDays(day, 1);
  }
}

/** Small screens start with the agenda, which needs no horizontal room; others with the month. */
function initialDisplay(): Display {
  try {
    const stored = localStorage.getItem(STORED_DISPLAY) as Display | null;
    if (stored && DISPLAYS.some((display) => display.id === stored)) {
      return stored;
    }
  } catch {
    // Fall through to the default.
  }
  return typeof window !== 'undefined' && window.matchMedia?.('(max-width: 599px)').matches ? 'agenda' : 'month';
}
