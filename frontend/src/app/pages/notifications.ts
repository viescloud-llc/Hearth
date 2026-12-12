import { Component, inject, signal } from '@angular/core';

import { Api } from '../api/api';
import { listNotifications } from '../api/fn/notifications/list-notifications';
import { markNotificationsRead } from '../api/fn/notifications/mark-notifications-read';
import { Notification } from '../api/models/notification';
import { HouseholdsStore } from '../core/households-store';
import { problemMessage } from '../core/problem';
import { WhenPipe } from '../core/when.pipe';

@Component({
  selector: 'app-notifications',
  imports: [WhenPipe],
  styles: `
    .unread {
      font-weight: 600;
    }
  `,
  template: `
    <section class="card wide">
      <h1>Notifications</h1>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      @if (notifications(); as list) {
        @if (list.length === 0) {
          <p class="muted">Nothing yet.</p>
        }
        <ul class="rows">
          @for (notification of list; track notification.id) {
            <li class="row" [class.unread]="!notification.read">
              <span>{{ notification.message }}</span>
              <span class="muted">{{ notification.createdAt | when: 'dateTime' }}</span>
            </li>
          }
        </ul>
      }
    </section>
  `,
})
export class Notifications {
  private readonly api = inject(Api);
  private readonly store = inject(HouseholdsStore);

  protected readonly notifications = signal<Notification[] | null>(null);
  protected readonly problem = signal<string | null>(null);

  constructor() {
    void this.load();
  }

  /** Shows what was unread as unread this once, and marks everything read. */
  private async load(): Promise<void> {
    try {
      const list = await this.api.invoke(listNotifications);
      this.notifications.set(list);
      if (list.some((notification) => !notification.read)) {
        await this.api.invoke(markNotificationsRead);
        await this.store.refresh();
      }
    } catch (error) {
      this.problem.set(problemMessage(error));
    }
  }
}
