import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { Api } from '../api/api';
import { changeOwnPassword } from '../api/fn/account/change-own-password';
import { problemMessage } from '../core/problem';
import { Session } from '../core/session';

@Component({
  selector: 'app-account',
  imports: [FormsModule],
  template: `
    <section class="card">
      <h1>Your account</h1>
      <p class="muted">Signed in as {{ session.user()?.username }}</p>
      <h2>Change password</h2>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      @if (done()) {
        <p class="message ok" role="status">Password changed. Your other devices have been signed out.</p>
      }
      <form (ngSubmit)="submit()">
        <label class="field">
          <span>Current password</span>
          <input type="password" name="currentPassword" autocomplete="current-password" required [(ngModel)]="currentPassword" />
        </label>
        <label class="field">
          <span>New password</span>
          <input type="password" name="newPassword" autocomplete="new-password" required [(ngModel)]="newPassword" />
          <span class="hint">8 to 72 characters.</span>
        </label>
        <label class="field">
          <span>New password again</span>
          <input type="password" name="repeatPassword" autocomplete="new-password" required [(ngModel)]="repeatPassword" />
        </label>
        <button class="button" type="submit" [disabled]="busy()">Change password</button>
      </form>
    </section>
  `,
})
export class Account {
  protected readonly session = inject(Session);
  private readonly api = inject(Api);

  protected currentPassword = '';
  protected newPassword = '';
  protected repeatPassword = '';
  protected readonly problem = signal<string | null>(null);
  protected readonly done = signal(false);
  protected readonly busy = signal(false);

  protected async submit(): Promise<void> {
    this.done.set(false);
    if (this.newPassword !== this.repeatPassword) {
      this.problem.set('The two new passwords are not the same.');
      return;
    }
    this.busy.set(true);
    this.problem.set(null);
    try {
      await this.api.invoke(changeOwnPassword, {
        body: { currentPassword: this.currentPassword, newPassword: this.newPassword },
      });
      this.currentPassword = this.newPassword = this.repeatPassword = '';
      this.done.set(true);
    } catch (error) {
      this.problem.set(problemMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
