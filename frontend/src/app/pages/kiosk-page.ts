import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, HostListener, computed, inject, signal, viewChild } from '@angular/core';

import { Api } from '../api/api';
import { createKioskEvent } from '../api/fn/kiosk/create-kiosk-event';
import { deleteKioskEvent } from '../api/fn/kiosk/delete-kiosk-event';
import { getKioskState } from '../api/fn/kiosk/get-kiosk-state';
import { getKioskView } from '../api/fn/kiosk/get-kiosk-view';
import { identifyOnKiosk } from '../api/fn/kiosk/identify-on-kiosk';
import { listKioskEvents } from '../api/fn/kiosk/list-kiosk-events';
import { listKioskProfiles } from '../api/fn/kiosk/list-kiosk-profiles';
import { lockKiosk } from '../api/fn/kiosk/lock-kiosk';
import { reportKioskActivity } from '../api/fn/kiosk/report-kiosk-activity';
import { signOutOfKiosk } from '../api/fn/kiosk/sign-out-of-kiosk';
import { updateKioskEvent } from '../api/fn/kiosk/update-kiosk-event';
import { KioskActingProfile } from '../api/models/kiosk-acting-profile';
import { KioskProfile } from '../api/models/kiosk-profile';
import { KioskState } from '../api/models/kiosk-state';
import { CalendarBoard, ViewSource } from '../calendar/calendar-board';
import { EventWriter } from '../calendar/event-writer';
import { UserFacingError, problemMessage, problemOf } from '../core/problem';
import { WhenPipe } from '../core/when.pipe';

type Pairing = 'checking' | 'unpaired' | 'pending' | 'paired';

/** How often a screen that cannot reach the server, or is waiting for approval, looks again. */
const RETRY_MS = 15_000;

/**
 * The server says something on the stream every 15 seconds. Silence for this long means the
 * connection died without the browser noticing, which a network that simply vanishes can cause.
 */
const SILENCE_MS = 40_000;

/** While someone is identified, touches are reported to the server at most this often. */
const ACTIVITY_REPORT_MS = 20_000;

const PIN_MAX = 8;

/** The state of an event stream the browser has given up on (EventSource.CLOSED). */
const STREAM_CLOSED = 2;

/** Opens the server's change notifications. Separate so tests can replace it. */
export const kioskStream = { open: (): EventSource => new EventSource('/api/kiosk/stream') };

/**
 * The kiosk: a household's family view on a shared screen, with nobody signed in. It reloads when
 * the server says something changed, keeps showing what it has when the connection is lost, and
 * reconnects by itself. To change anything, someone says who they are; that lasts until the screen
 * has been left alone for a while.
 */
@Component({
  selector: 'app-kiosk-page',
  imports: [CalendarBoard, WhenPipe],
  templateUrl: './kiosk-page.html',
  styleUrl: './kiosk-page.scss',
})
export class KioskPage {
  private readonly api = inject(Api);
  private readonly board = viewChild(CalendarBoard);

  protected readonly pairing = signal<Pairing>('checking');
  protected readonly state = signal<KioskState | null>(null);
  /** False while the server cannot be reached. */
  protected readonly online = signal(true);
  protected readonly now = signal(new Date());

  /** Who is identified on the screen right now. */
  protected readonly acting = signal<KioskActingProfile | null>(null);

  // "Who are you?"
  protected readonly choosing = signal(false);
  protected readonly profiles = signal<KioskProfile[]>([]);
  protected readonly chosen = signal<KioskProfile | null>(null);
  protected readonly pin = signal('');
  protected readonly unlock = signal(false);
  protected readonly pickerProblem = signal<string | null>(null);
  protected readonly digits = ['1', '2', '3', '4', '5', '6', '7', '8', '9'];
  /** Settles the change that was waiting for someone to say who they are. */
  private waiting: { resolve: () => void; reject: (reason: unknown) => void } | null = null;

  /** Sends changes as whoever is identified, asking first when nobody is. */
  private readonly writer: EventWriter = {
    create: (calendarId, body) => this.asSomeone(() => this.api.invoke(createKioskEvent, { calendarId, body })),
    update: (calendarId, eventId, scope, body) =>
      this.asSomeone(() => this.api.invoke(updateKioskEvent, { calendarId, eventId, scope, body })),
    remove: (calendarId, eventId, scope, etag) =>
      this.asSomeone(() => this.api.invoke(deleteKioskEvent, { calendarId, eventId, scope, etag })),
  };

  protected readonly source = computed<ViewSource>(() => ({
    title: '',
    canConfigure: false,
    // A view-only link shows the calendar and nothing more.
    canEdit: this.state()?.permission === 'WRITE',
    writer: this.writer,
    touch: true,
    load: () => this.api.invoke(getKioskView),
    update: () => Promise.reject(new Error('A kiosk does not configure its view')),
    events: (from, to) => this.api.invoke(listKioskEvents, { from: from.toISOString(), to: to.toISOString() }),
  }));

  private stream: EventSource | null = null;
  /** When the stream last said anything at all. */
  private lastHeard = Date.now();
  private lastActivityReport = 0;

  constructor() {
    const clock = setInterval(() => {
      this.now.set(new Date());
      this.expireIfIdle();
    }, 5_000);
    const retry = setInterval(() => {
      if (this.stream && Date.now() - this.lastHeard > SILENCE_MS) {
        this.stream.close();
        this.stream = null;
        this.online.set(false);
      }
      // While everything is fine the server pushes changes; otherwise keep trying.
      if (!this.online() || this.pairing() !== 'paired' || !this.stream) {
        void this.check();
      }
    }, RETRY_MS);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(clock);
      clearInterval(retry);
      this.stream?.close();
    });
    void this.check();
  }

  protected boardOnline(online: boolean): void {
    this.online.set(online);
  }

  // ---- Who are you?

  /** Opens the picker, for someone who wants to be identified before doing anything. */
  protected async whoAreYou(): Promise<void> {
    try {
      await this.identify();
    } catch {
      // Closing the picker without choosing is not an error here.
    }
  }

  protected choose(profile: KioskProfile): void {
    this.chosen.set(profile);
    this.pin.set('');
    this.unlock.set(false);
    this.pickerProblem.set(null);
    if (!profile.hasPin) {
      void this.confirm();
    }
  }

  protected press(digit: string): void {
    if (this.pin().length < PIN_MAX) {
      this.pin.set(this.pin() + digit);
    }
  }

  protected erase(): void {
    this.pin.set(this.pin().slice(0, -1));
  }

  protected async confirm(): Promise<void> {
    const profile = this.chosen();
    if (!profile) {
      return;
    }
    try {
      const acting = await this.api.invoke(identifyOnKiosk, {
        body: { profileId: profile.id, pin: profile.hasPin ? this.pin() : undefined, unlock: this.unlock() },
      });
      this.acting.set(acting);
      this.lastActivityReport = Date.now();
      this.choosing.set(false);
      this.waiting?.resolve();
      this.waiting = null;
      // Unlocking changes what the screen may show.
      void this.board()?.reload();
    } catch (error) {
      this.pin.set('');
      this.pickerProblem.set(problemMessage(error));
    }
  }

  protected cancelChoosing(): void {
    this.choosing.set(false);
    this.waiting?.reject(new UserFacingError('Say who you are to change the calendar.'));
    this.waiting = null;
  }

  /** "Lock now": puts the person's own calendars away but keeps them identified. */
  protected async lockNow(): Promise<void> {
    await this.api.invoke(lockKiosk);
    const acting = this.acting();
    this.acting.set(acting ? { ...acting, unlocked: false } : null);
    void this.board()?.reload();
  }

  /** "Done": nobody is at the screen any more. */
  protected async done(): Promise<void> {
    await this.api.invoke(signOutOfKiosk).catch(() => undefined);
    this.acting.set(null);
    void this.board()?.reload();
  }

  protected async switchPerson(): Promise<void> {
    await this.done();
    await this.whoAreYou();
  }

  /** Any touch or key press counts as someone being at the screen. */
  @HostListener('document:pointerdown')
  @HostListener('document:keydown')
  protected touched(): void {
    if (!this.acting() || Date.now() - this.lastActivityReport < ACTIVITY_REPORT_MS) {
      return;
    }
    this.lastActivityReport = Date.now();
    this.api.invoke(reportKioskActivity).then(
      (state) => this.acting.set(state.acting ?? null),
      () => undefined,
    );
  }

  /** The identification ends by itself once the screen has been left alone long enough. */
  private expireIfIdle(): void {
    const acting = this.acting();
    if (acting && new Date(acting.expiresAt).getTime() <= Date.now()) {
      this.acting.set(null);
      void this.board()?.reload();
    }
  }

  /** Resolves once someone is identified; rejects when the picker is closed without choosing. */
  private async identify(): Promise<void> {
    if (this.waiting) {
      this.waiting.reject(new UserFacingError('Say who you are to change the calendar.'));
    }
    this.chosen.set(null);
    this.pin.set('');
    this.pickerProblem.set(null);
    this.profiles.set(await this.api.invoke(listKioskProfiles));
    this.choosing.set(true);
    return new Promise<void>((resolve, reject) => (this.waiting = { resolve, reject }));
  }

  /** Runs a change as the identified person, asking who they are first if need be. */
  private async asSomeone<T>(change: () => Promise<T>): Promise<T> {
    if (!this.acting()) {
      await this.identify();
    }
    try {
      return await change();
    } catch (error) {
      // The server's clock had already ended the identification: ask again and retry once.
      if (problemOf(error).code === 'who-are-you') {
        this.acting.set(null);
        await this.identify();
        return change();
      }
      throw error;
    }
  }

  // ---- Connection

  /** Finds out where this screen stands and connects accordingly. */
  private async check(): Promise<void> {
    try {
      const state = await this.api.invoke(getKioskState);
      const wasOffline = !this.online();
      this.state.set(state);
      this.acting.set(state.acting ?? null);
      this.online.set(true);
      this.pairing.set(state.state === 'APPROVED' ? 'paired' : 'pending');
      this.listen();
      if (wasOffline) {
        void this.board()?.reload();
      }
    } catch (error) {
      if (error instanceof HttpErrorResponse && error.status === 401) {
        // Not paired, or the pairing was revoked: there is nothing more to show.
        this.pairing.set('unpaired');
        this.state.set(null);
        this.acting.set(null);
        this.stream?.close();
        this.stream = null;
      } else {
        // The server cannot be reached. Whatever is on screen stays there.
        this.online.set(false);
      }
    }
  }

  private listen(): void {
    if (this.stream) {
      return;
    }
    const stream = kioskStream.open();
    this.stream = stream;
    this.lastHeard = Date.now();
    stream.addEventListener('ping', () => (this.lastHeard = Date.now()));
    stream.addEventListener('connected', () => {
      this.lastHeard = Date.now();
      // Also runs after the browser has reconnected by itself: catch up on what was missed.
      this.online.set(true);
      void this.board()?.reload();
    });
    stream.addEventListener('changed', () => {
      this.lastHeard = Date.now();
      if (this.pairing() === 'paired') {
        void this.board()?.reload();
      } else {
        void this.check();
      }
    });
    stream.addEventListener('revoked', () => void this.check());
    stream.onerror = () => {
      this.online.set(false);
      // The browser retries by itself unless the server refused outright; then start over.
      if (stream.readyState === STREAM_CLOSED) {
        this.stream = null;
        void this.check();
      }
    };
  }
}
