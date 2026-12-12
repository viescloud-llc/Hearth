import { Component, inject, signal } from '@angular/core';

import { Api } from '../api/api';
import { listAuditEntries } from '../api/fn/audit/list-audit-entries';
import { AuditEntry } from '../api/models/audit-entry';
import { problemMessage } from '../core/problem';
import { WhenPipe } from '../core/when.pipe';

const ACTIONS: Record<string, string> = {
  CREATED: 'added',
  UPDATED: 'changed',
  UPDATED_ALL: 'changed every occurrence of',
  DELETED: 'deleted',
  DELETED_ALL: 'deleted every occurrence of',
};

/**
 * Who changed what. Google records every change made through Hearth as made by the calendar's
 * owner; this page shows the owner who it really was.
 */
@Component({
  selector: 'app-activity',
  imports: [WhenPipe],
  template: `
    <section class="card wide">
      <h1>Activity</h1>
      <p class="muted">
        Changes other people made to calendars you manage, and changes made on the kiosk screens of households you
        manage. Google Calendar itself shows all of these as made by the calendar's owner.
      </p>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      @if (entries(); as list) {
        @if (list.length === 0) {
          <p class="muted">Nothing yet.</p>
        }
        <ul class="rows">
          @for (entry of list; track entry.id) {
            <li class="row">
              <span>
                <strong>{{ entry.actorName }}</strong> {{ describe(entry.action) }}
                <strong>{{ entry.summary || '(No title)' }}</strong>
                <span class="muted"> in {{ entry.calendarName }}{{ entry.onKiosk ? ' · on a kiosk screen' : '' }}</span>
              </span>
              <span class="muted">{{ entry.at | when: 'dateTime' }}</span>
            </li>
          }
        </ul>
      }
    </section>
  `,
})
export class Activity {
  protected readonly entries = signal<AuditEntry[] | null>(null);
  protected readonly problem = signal<string | null>(null);

  constructor() {
    inject(Api)
      .invoke(listAuditEntries)
      .then(
        (entries) => this.entries.set(entries),
        (error) => this.problem.set(problemMessage(error)),
      );
  }

  protected describe(action: string): string {
    return ACTIONS[action] ?? 'changed';
  }
}
