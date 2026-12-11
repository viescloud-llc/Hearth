import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Api } from '../api/api';
import { listConnectionCalendars } from '../api/fn/calendars/list-connection-calendars';
import { refreshConnection } from '../api/fn/calendars/refresh-connection';
import { disconnect } from '../api/fn/connections/disconnect';
import { listConnections } from '../api/fn/connections/list-connections';
import { startGoogleConnection } from '../api/fn/connections/start-google-connection';
import { ConnectionCalendar } from '../api/models/connection-calendar';
import { ConnectionView } from '../api/models/connection-view';
import { HouseholdsStore } from '../core/households-store';
import { problemMessage } from '../core/problem';
import { Session } from '../core/session';

/** What the callback from Google reports in the address, in words. */
const RESULTS: Record<string, { ok: boolean; text: string }> = {
  connected: { ok: true, text: 'The Google account is connected. Its calendars are being copied now.' },
  declined: { ok: false, text: 'Nothing was connected, because access was not granted at Google.' },
  'state-mismatch': { ok: false, text: 'That answer from Google did not match a request from this browser. Please try again.' },
  'no-offline-access': {
    ok: false,
    text: "Google did not grant lasting access. Remove Hearth from your Google account's connected apps and try again.",
  },
  'not-a-manager': { ok: false, text: 'Only the owner or a maintainer can connect an account for a household.' },
};

const ACCESS_NAMES = { OWNER: 'can change', WRITER: 'can change', READER: 'read only' } as const;

/** Sends the browser to another site. Separate so tests can replace it. */
export const navigation = { go: (url: string) => window.location.assign(url) };

@Component({
  selector: 'app-connections',
  imports: [DatePipe, RouterLink],
  styles: `
    .calendars {
      flex-basis: 100%;
      margin: 0;
      padding: 0 0 0 var(--hearth-space-2);
      list-style: none;
    }

    .calendars li {
      display: flex;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: var(--hearth-space-1);
      padding: 0.25rem 0;
    }

    .dot {
      display: inline-block;
      width: 0.75rem;
      height: 0.75rem;
      margin-right: 0.5rem;
      border-radius: 50%;
    }

    .panel {
      flex-basis: 100%;
    }
  `,
  template: `
    <section class="card wide">
      <h1>Connections</h1>
      <p class="muted">
        Connect a Google account to bring its calendars into Hearth. Nothing is visible to a household until you share it.
      </p>
      @if (outcome(); as message) {
        <p class="message" [class.ok]="message.ok" [class.problem]="!message.ok" role="status">{{ message.text }}</p>
      }
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }

      @if (!session.status()?.googleConfigured) {
        <p class="message warning">
          Google is not set up on this instance yet.
          @if (session.user()?.instanceAdmin) {
            Enter the base URL and the Google client details in <a routerLink="/admin/settings">instance settings</a>.
          } @else {
            Ask the instance admin to enter the Google details.
          }
        </p>
      } @else {
        <p class="actions">
          <button type="button" class="button" [disabled]="busy()" (click)="connect()">Connect a Google account</button>
          @for (household of managed(); track household.id) {
            <button type="button" class="button secondary" [disabled]="busy()" (click)="connect(household.id)">
              Connect an account for {{ household.name }}
            </button>
          }
        </p>
      }

      @if (connections(); as list) {
        @if (list.length === 0) {
          <p class="muted">No accounts are connected yet.</p>
        }
        <ul class="rows">
          @for (connection of list; track connection.id) {
            <li class="row">
              <span>
                <strong>{{ connection.accountLabel }}</strong>
                <span class="muted"> · Google · {{ connection.householdName ? 'owned by ' + connection.householdName : 'yours' }}</span>
              </span>
              <span class="actions">
                @if (connection.state === 'ACTIVE') {
                  <button type="button" class="button secondary" [disabled]="busy()" (click)="refresh(connection)">Refresh now</button>
                }
                <button type="button" class="button danger" (click)="confirming.set(connection.id)">Disconnect</button>
              </span>

              @if (connection.state === 'NEEDS_ATTENTION') {
                <div class="panel">
                  <p class="message warning">
                    Google no longer accepts Hearth's access to this account, so its calendars are not being updated.
                  </p>
                  <button type="button" class="button" [disabled]="busy()" (click)="connect(connection.householdId)">Connect it again</button>
                </div>
              }
              @if (confirming() === connection.id) {
                <div class="panel">
                  <p>
                    Disconnect {{ connection.accountLabel }}? Hearth's access at Google is withdrawn and every copy of its
                    calendars is deleted from Hearth. Nothing changes in Google Calendar itself.
                  </p>
                  <button type="button" class="button danger" (click)="remove(connection)">Yes, disconnect</button>
                  <button type="button" class="button secondary" (click)="confirming.set(null)">Cancel</button>
                </div>
              }

              <ul class="calendars">
                @for (calendar of calendars()[connection.id] ?? []; track calendar.id) {
                  <li>
                    <span><span class="dot" [style.background]="calendar.colour ?? 'var(--hearth-color-border)'"></span>{{ calendar.name }}</span>
                    <span class="muted">
                      {{ accessNames[calendar.access] }} ·
                      @if (calendar.lastSyncedAt) {
                        {{ calendar.eventCount }} events · updated {{ calendar.lastSyncedAt | date: 'short' }}
                      } @else {
                        being copied…
                      }
                    </span>
                  </li>
                }
              </ul>
            </li>
          }
        </ul>
      }
    </section>
  `,
})
export class Connections {
  /** Query parameter set by the redirect back from Google. */
  readonly result = input<string>();

  protected readonly session = inject(Session);
  private readonly store = inject(HouseholdsStore);
  private readonly api = inject(Api);

  protected readonly accessNames = ACCESS_NAMES;
  protected readonly connections = signal<ConnectionView[] | null>(null);
  protected readonly calendars = signal<Record<string, ConnectionCalendar[]>>({});
  protected readonly problem = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly confirming = signal<string | null>(null);

  protected readonly managed = computed(() => this.store.households().filter((household) => household.role !== 'MEMBER'));

  protected readonly outcome = computed(() => {
    const result = this.result();
    if (!result) {
      return null;
    }
    return RESULTS[result] ?? { ok: false, text: 'Connecting the Google account failed. Please try again.' };
  });

  constructor() {
    void this.attempt(async () => undefined);
  }

  /** Leaves Hearth for Google's consent page; Google sends the browser back here afterwards. */
  protected connect(householdId?: string): Promise<void> {
    return this.attempt(async () => {
      const started = await this.api.invoke(startGoogleConnection, { body: { householdId } });
      navigation.go(started.authorizationUrl);
    });
  }

  protected refresh(connection: ConnectionView): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(refreshConnection, { connectionId: connection.id });
    });
  }

  protected remove(connection: ConnectionView): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(disconnect, { connectionId: connection.id });
      this.confirming.set(null);
    });
  }

  /** Runs a change, then reloads the connections and their calendars. */
  private async attempt(change: () => Promise<void>): Promise<void> {
    this.busy.set(true);
    this.problem.set(null);
    try {
      await change();
    } catch (error) {
      this.problem.set(problemMessage(error));
    }
    try {
      const list = await this.api.invoke(listConnections);
      const calendars: Record<string, ConnectionCalendar[]> = {};
      await Promise.all(
        list.map(async (connection) => {
          calendars[connection.id] = await this.api.invoke(listConnectionCalendars, { connectionId: connection.id });
        }),
      );
      this.connections.set(list);
      this.calendars.set(calendars);
    } catch (error) {
      this.problem.set(problemMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
