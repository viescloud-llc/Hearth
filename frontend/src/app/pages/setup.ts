import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';

import { problemMessage } from '../core/problem';
import { Session } from '../core/session';
import { AccountFields } from './account-fields';

/** First-run wizard: creates the first user, who becomes the instance admin. */
@Component({
  selector: 'app-setup',
  imports: [FormsModule, AccountFields],
  template: `
    <section class="card">
      <h1>Set up Hearth</h1>
      <p class="muted">
        This instance has no users yet. Create the first account; it will be the instance admin.
      </p>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      <form (ngSubmit)="submit()">
        <label class="field">
          <span>Setup code</span>
          <input type="text" name="setupCode" autocomplete="off" required [(ngModel)]="setupCode" />
          <span class="hint">Printed in the server log when Hearth started, or set as HEARTH_SETUP_CODE.</span>
        </label>
        <app-account-fields [(username)]="username" [(displayName)]="displayName" [(password)]="password" />
        <button class="button" type="submit" [disabled]="busy()">Create the instance admin</button>
      </form>
    </section>
  `,
})
export class Setup {
  private readonly session = inject(Session);
  private readonly router = inject(Router);

  protected setupCode = '';
  protected readonly username = signal('');
  protected readonly displayName = signal('');
  protected readonly password = signal('');
  protected readonly problem = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected async submit(): Promise<void> {
    this.busy.set(true);
    this.problem.set(null);
    try {
      await this.session.completeSetup(this.setupCode, {
        username: this.username(),
        displayName: this.displayName(),
        password: this.password(),
      });
      await this.router.navigateByUrl('/admin/settings');
    } catch (error) {
      this.problem.set(problemMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
