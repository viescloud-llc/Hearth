import { Component, inject } from '@angular/core';

import { Api } from '../api/api';
import { getPersonalView } from '../api/fn/views/get-personal-view';
import { listPersonalViewEvents } from '../api/fn/views/list-personal-view-events';
import { updatePersonalView } from '../api/fn/views/update-personal-view';
import { CalendarBoard, ViewSource } from '../calendar/calendar-board';

/** The signed-in person's own view: their calendars plus whichever shared ones they chose to see. */
@Component({
  selector: 'app-calendar-page',
  imports: [CalendarBoard],
  template: `<app-calendar-board [source]="source" />`,
})
export class CalendarPage {
  private readonly api = inject(Api);

  protected readonly source: ViewSource = {
    title: 'My calendar',
    canConfigure: true,
    canEdit: true,
    load: () => this.api.invoke(getPersonalView),
    update: (change) => this.api.invoke(updatePersonalView, { body: change }),
    events: (from, to) => this.api.invoke(listPersonalViewEvents, { from: from.toISOString(), to: to.toISOString() }),
  };
}
