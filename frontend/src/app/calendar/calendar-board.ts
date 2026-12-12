import { Component, DestroyRef, computed, effect, inject, input, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { AvailableCalendar } from '../api/models/available-calendar';
import { Occurrence } from '../api/models/occurrence';
import { ViewConfiguration } from '../api/models/view-configuration';
import { ViewUpdate } from '../api/models/view-update';
import { problemMessage } from '../core/problem';
import { CalendarWidget } from './calendar-widget';
import { EventWriter } from './event-writer';
import { DialogRequest, EventDialog } from './event-dialog';

/**
 * Where a board gets its view from. The personal view and a household's family view are the same
 * board with a different source.
 */
export interface ViewSource {
  title: string;
  /** Whether the viewer may change which calendars the view shows and how it is coloured. */
  canConfigure: boolean;
  /** Whether events can be created, changed and deleted from this board at all. */
  canEdit: boolean;
  /** How changes are sent; absent means as the signed-in user. */
  writer?: EventWriter;
  /** Offer touch entry in the event dialog. */
  touch?: boolean;
  load(): Promise<ViewConfiguration>;
  update(change: ViewUpdate): Promise<ViewConfiguration>;
  events(from: Date, to: Date): Promise<Occurrence[]>;
}

/** How often the board looks for changes made elsewhere, while it is on screen. */
const REFRESH_MS = 60_000;

/**
 * A view on screen: reads the stored configuration (layout, theme, calendars, colouring), arranges
 * the calendar widget and its settings panel accordingly, and opens the event dialog.
 */
@Component({
  selector: 'app-calendar-board',
  imports: [CalendarWidget, EventDialog, RouterLink],
  templateUrl: './calendar-board.html',
  styleUrl: './calendar-board.scss',
  host: { '[class]': '"layout-" + (view()?.layout ?? "standard")' },
})
export class CalendarBoard {
  readonly source = input.required<ViewSource>();
  /** For unattended screens: a failed reload keeps the last data instead of showing an error. */
  readonly keepOnFailure = input(false);
  /** For unattended screens: stay on the current day as days pass. */
  readonly followToday = input(false);
  /** Shown as the heading; hidden when empty. */
  readonly showTitle = input(true);

  /** Whether the last attempt to load events succeeded. */
  readonly online = output<boolean>();

  protected readonly view = signal<ViewConfiguration | null>(null);
  protected readonly occurrences = signal<Occurrence[]>([]);
  protected readonly problem = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly dialog = signal<DialogRequest | null>(null);
  protected readonly settingsOpen = signal(false);

  private range: { from: Date; to: Date } | null = null;
  /** Counts loads, so a slow answer for an earlier period cannot overwrite a newer one. */
  private latestLoad = 0;

  protected readonly shown = computed<AvailableCalendar[]>(() =>
    (this.view()?.calendars ?? []).filter((entry) => entry.shown).map((entry) => entry.calendar),
  );
  protected readonly writable = computed(() =>
    this.source().canEdit ? this.shown().filter((calendar) => calendar.level === 'WRITE') : [],
  );
  /** What the dialog and widget see: nothing is changeable on a board that cannot edit. */
  protected readonly displayed = computed(() =>
    this.source().canEdit ? this.occurrences() : this.occurrences().map((occurrence) => ({ ...occurrence, canWrite: false })),
  );

  /** The titles used most among what is on screen, offered for one-tap entry. */
  protected readonly suggestions = computed(() => {
    const counts = new Map<string, number>();
    for (const occurrence of this.occurrences()) {
      const title = occurrence.summary?.trim();
      if (title) {
        counts.set(title, (counts.get(title) ?? 0) + 1);
      }
    }
    return [...counts.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).slice(0, 6).map(([title]) => title);
  });

  /** The settings panel lists calendars under where they come from. */
  protected readonly groups = computed(() => {
    const groups = new Map<string, { label: string; entries: ViewConfiguration['calendars'] }>();
    for (const entry of this.view()?.calendars ?? []) {
      const label = entry.calendar.own ? 'Mine' : (entry.calendar.householdName ?? 'Shared');
      const group = groups.get(label) ?? { label, entries: [] };
      group.entries.push(entry);
      groups.set(label, group);
    }
    return [...groups.values()];
  });

  constructor() {
    effect(() => {
      const source = this.source();
      this.view.set(null);
      this.occurrences.set([]);
      void this.run(async () => this.apply(await source.load()));
    });
    const timer = setInterval(() => {
      if (document.visibilityState === 'visible' && !this.dialog()) {
        void this.loadEvents();
      }
    }, REFRESH_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  protected setRange(range: { from: Date; to: Date }): void {
    this.range = range;
    void this.loadEvents();
  }

  protected toggleCalendar(calendarId: string, shown: boolean): Promise<void> {
    return this.run(async () => this.apply(await this.source().update({ shown: { [calendarId]: shown } })));
  }

  protected setDefaultCalendar(calendarId: string): Promise<void> {
    const change = calendarId ? { defaultCalendarId: calendarId } : { clearDefaultCalendar: true };
    return this.run(async () => this.apply(await this.source().update(change)));
  }

  /** Looks again at the view and its events; for when something is known to have changed. */
  async reload(): Promise<void> {
    try {
      this.view.set(await this.source().load());
      this.online.emit(true);
    } catch (error) {
      this.online.emit(false);
      if (!this.keepOnFailure()) {
        this.problem.set(problemMessage(error));
      }
      return;
    }
    await this.loadEvents();
  }

  protected setColourBy(colourBy: string): Promise<void> {
    return this.run(async () => this.apply(await this.source().update({ colourBy: colourBy as 'CALENDAR' | 'PERSON' })));
  }

  protected dialogClosed(changed: boolean): void {
    this.dialog.set(null);
    if (changed) {
      void this.loadEvents();
    }
  }

  private apply(view: ViewConfiguration): void {
    this.view.set(view);
    // The theme is a set of named design values selected on the document.
    document.documentElement.dataset['theme'] = view.theme;
    void this.loadEvents();
  }

  private async loadEvents(): Promise<void> {
    const range = this.range;
    if (!range || !this.view()) {
      return;
    }
    const mine = ++this.latestLoad;
    this.loading.set(true);
    try {
      const occurrences = await this.source().events(range.from, range.to);
      if (mine === this.latestLoad) {
        this.occurrences.set(occurrences);
        this.problem.set(null);
        this.online.emit(true);
      }
    } catch (error) {
      if (mine === this.latestLoad) {
        this.online.emit(false);
        // An unattended screen keeps what it has; a person at a desk is told.
        if (!this.keepOnFailure()) {
          this.problem.set(problemMessage(error));
        }
      }
    } finally {
      if (mine === this.latestLoad) {
        this.loading.set(false);
      }
    }
  }

  private async run(action: () => Promise<void>): Promise<void> {
    try {
      await action();
    } catch (error) {
      this.problem.set(problemMessage(error));
    }
  }
}
