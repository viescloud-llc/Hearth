import { Component, inject, signal } from '@angular/core';

import { Api } from '../api/api';
import { getStatus } from '../api/fn/status/get-status';
import { InstanceStatus } from '../api/models/instance-status';

type ServerState =
  | { kind: 'loading' }
  | { kind: 'connected'; status: InstanceStatus }
  | { kind: 'unreachable' };

/** Placeholder landing page: proves the frontend reaches the backend through the generated client. */
@Component({
  selector: 'app-home',
  templateUrl: './home.html',
  styleUrl: './home.scss',
})
export class Home {
  private readonly api = inject(Api);

  protected readonly server = signal<ServerState>({ kind: 'loading' });

  constructor() {
    this.api.invoke(getStatus).then(
      (status) => this.server.set({ kind: 'connected', status }),
      () => this.server.set({ kind: 'unreachable' }),
    );
  }
}
