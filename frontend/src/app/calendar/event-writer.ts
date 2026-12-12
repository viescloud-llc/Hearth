import { Injectable, inject } from '@angular/core';

import { Api } from '../api/api';
import { createEvent } from '../api/fn/events/create-event';
import { deleteEvent } from '../api/fn/events/delete-event';
import { updateEvent } from '../api/fn/events/update-event';
import { EventInput } from '../api/models/event-input';

export type Scope = 'THIS' | 'ALL';

/**
 * How changes to events reach the server. A signed-in person writes as themselves; a kiosk writes
 * as whoever is identified on it, through its own endpoints.
 */
export interface EventWriter {
  create(calendarId: string, body: EventInput): Promise<unknown>;
  update(calendarId: string, eventId: string, scope: Scope, body: EventInput): Promise<unknown>;
  remove(calendarId: string, eventId: string, scope: Scope, etag: string | undefined): Promise<unknown>;
}

/** Writes as the signed-in user. */
@Injectable({ providedIn: 'root' })
export class UserEventWriter implements EventWriter {
  private readonly api = inject(Api);

  create(calendarId: string, body: EventInput) {
    return this.api.invoke(createEvent, { calendarId, body });
  }

  update(calendarId: string, eventId: string, scope: Scope, body: EventInput) {
    return this.api.invoke(updateEvent, { calendarId, eventId, scope, body });
  }

  remove(calendarId: string, eventId: string, scope: Scope, etag: string | undefined) {
    return this.api.invoke(deleteEvent, { calendarId, eventId, scope, etag });
  }
}
