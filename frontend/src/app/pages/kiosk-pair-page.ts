import { Component, effect, inject, input, signal } from '@angular/core';
import { Router } from '@angular/router';

import { Api } from '../api/api';
import { pairKiosk } from '../api/fn/kiosk/pair-kiosk';
import { problemMessage } from '../core/problem';

/**
 * Where a kiosk link leads. Exchanges the link for a device session and moves on at once, replacing
 * this page in the history so the link's secret does not stay in the address bar.
 */
@Component({
  selector: 'app-kiosk-pair-page',
  template: `
    <section class="card">
      <h1>Hearth</h1>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
        <p class="muted">Ask the household's owner or a maintainer for a new kiosk link.</p>
      } @else {
        <p class="muted">Pairing this screen…</p>
      }
    </section>
  `,
})
export class KioskPairPage {
  /** Route parameter: the link's secret. */
  readonly token = input.required<string>();

  private readonly api = inject(Api);
  private readonly router = inject(Router);

  protected readonly problem = signal<string | null>(null);

  constructor() {
    effect(() => {
      const token = this.token();
      this.api.invoke(pairKiosk, { body: { token } }).then(
        () => this.router.navigateByUrl('/kiosk', { replaceUrl: true }),
        (error) => this.problem.set(problemMessage(error)),
      );
    });
  }
}
