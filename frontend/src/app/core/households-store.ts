import { Injectable, inject, signal } from '@angular/core';

import { Api } from '../api/api';
import { listHouseholds } from '../api/fn/households/list-households';
import { listNotifications } from '../api/fn/notifications/list-notifications';
import { HouseholdSummary } from '../api/models/household-summary';

/** The signed-in user's households and unread notifications, shown in the application bar. */
@Injectable({ providedIn: 'root' })
export class HouseholdsStore {
  private readonly api = inject(Api);

  readonly households = signal<HouseholdSummary[]>([]);
  readonly unread = signal(0);

  /** Counts refreshes, so an answer that arrives after a newer one was asked for is dropped. */
  private latest = 0;

  async refresh(): Promise<void> {
    const mine = ++this.latest;
    try {
      const [households, notifications] = await Promise.all([
        this.api.invoke(listHouseholds),
        this.api.invoke(listNotifications),
      ]);
      if (mine !== this.latest) {
        return;
      }
      this.households.set(households);
      this.unread.set(notifications.filter((notification) => !notification.read).length);
    } catch {
      // Signed out or offline: the bar simply shows nothing.
      this.clear();
    }
  }

  clear(): void {
    this.latest++;
    this.households.set([]);
    this.unread.set(0);
  }
}
