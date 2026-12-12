import { Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Api } from '../api/api';
import { getFamilyView } from '../api/fn/views/get-family-view';
import { listFamilyViewEvents } from '../api/fn/views/list-family-view-events';
import { updateFamilyView } from '../api/fn/views/update-family-view';
import { CalendarBoard, ViewSource } from '../calendar/calendar-board';
import { HouseholdsStore } from '../core/households-store';

/** A household's family view for its signed-in members: everything shared with the household, combined. */
@Component({
  selector: 'app-family-calendar-page',
  imports: [CalendarBoard, RouterLink],
  template: `
    <p class="back"><a [routerLink]="['/households', id()]">‹ Household</a></p>
    <app-calendar-board [source]="source()" />
  `,
  styles: `
    .back {
      max-width: 96rem;
      margin: 0 auto var(--hearth-space-1);
    }
  `,
})
export class FamilyCalendarPage {
  /** Route parameter: the household. */
  readonly id = input.required<string>();

  private readonly api = inject(Api);
  private readonly store = inject(HouseholdsStore);

  protected readonly source = computed<ViewSource>(() => {
    const householdId = this.id();
    const household = this.store.households().find((candidate) => candidate.id === householdId);
    return {
      title: household ? `${household.name} family calendar` : 'Family calendar',
      // Owner and maintainers choose what the family view shows; everyone may edit what is shared for changing.
      canConfigure: !!household && household.role !== 'MEMBER',
      canEdit: true,
      load: () => this.api.invoke(getFamilyView, { householdId }),
      update: (change) => this.api.invoke(updateFamilyView, { householdId, body: change }),
      events: (from, to) => this.api.invoke(listFamilyViewEvents, { householdId, from: from.toISOString(), to: to.toISOString() }),
    };
  });
}
