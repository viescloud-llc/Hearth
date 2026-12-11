import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { Api } from '../../api/api';
import { createUser } from '../../api/fn/admin/create-user';
import { listUsers } from '../../api/fn/admin/list-users';
import { resetUserPassword } from '../../api/fn/admin/reset-user-password';
import { setInstanceAdmin } from '../../api/fn/admin/set-instance-admin';
import { UserAccount } from '../../api/models/user-account';
import { problemMessage } from '../../core/problem';
import { Session } from '../../core/session';
import { AccountFields } from '../account-fields';

@Component({
  selector: 'app-admin-users',
  imports: [FormsModule, AccountFields],
  styles: `
    .users {
      list-style: none;
      margin: 0 0 var(--hearth-space-3);
      padding: 0;
    }

    .user {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: var(--hearth-space-1);
      padding: var(--hearth-space-1) 0;
      border-bottom: 1px solid var(--hearth-color-border);
    }

    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--hearth-space-1);
    }

    .reset {
      flex-basis: 100%;
    }
  `,
  template: `
    <section class="card wide">
      <h1>Users</h1>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      @if (notice(); as message) {
        <p class="message ok" role="status">{{ message }}</p>
      }
      <ul class="users">
        @for (user of users(); track user.id) {
          <li class="user">
            <span>
              <strong>{{ user.displayName }}</strong>
              <span class="muted"> {{ user.username }}</span>
              @if (user.instanceAdmin) {
                <span class="muted"> · instance admin</span>
              }
            </span>
            <span class="actions">
              <button type="button" class="button secondary" (click)="toggleAdmin(user)">
                {{ user.instanceAdmin ? 'Remove admin role' : 'Make instance admin' }}
              </button>
              <button type="button" class="button secondary" (click)="startReset(user)">Reset password</button>
            </span>
            @if (resetting() === user.id) {
              <form class="reset" (ngSubmit)="reset(user)">
                <label class="field">
                  <span>New password for {{ user.username }}</span>
                  <input type="password" name="resetPassword" autocomplete="new-password" required [(ngModel)]="resetPassword" />
                  <span class="hint">8 to 72 characters. They will be signed out everywhere.</span>
                </label>
                <button class="button" type="submit">Set password</button>
                <button class="button secondary" type="button" (click)="resetting.set(null)">Cancel</button>
              </form>
            }
          </li>
        }
      </ul>

      <h2>Add a user</h2>
      <form (ngSubmit)="create()">
        <app-account-fields [(username)]="username" [(displayName)]="displayName" [(password)]="password" />
        <button class="button" type="submit" [disabled]="busy()">Add user</button>
      </form>
    </section>
  `,
})
export class AdminUsers {
  private readonly api = inject(Api);
  private readonly session = inject(Session);

  protected readonly users = signal<UserAccount[]>([]);
  protected readonly username = signal('');
  protected readonly displayName = signal('');
  protected readonly password = signal('');
  protected readonly resetting = signal<string | null>(null);
  protected resetPassword = '';
  protected readonly problem = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly busy = signal(false);

  constructor() {
    void this.attempt(async () => undefined);
  }

  protected create(): Promise<void> {
    return this.attempt(async () => {
      const created = await this.api.invoke(createUser, {
        body: { username: this.username(), displayName: this.displayName(), password: this.password() },
      });
      this.username.set('');
      this.displayName.set('');
      this.password.set('');
      return `Added ${created.username}.`;
    });
  }

  protected toggleAdmin(user: UserAccount): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(setInstanceAdmin, { id: user.id, body: { instanceAdmin: !user.instanceAdmin } });
      // Removing one's own role changes what this session may do.
      await this.session.refreshUser();
      return undefined;
    });
  }

  protected startReset(user: UserAccount): void {
    this.resetPassword = '';
    this.resetting.set(user.id);
  }

  protected reset(user: UserAccount): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(resetUserPassword, { id: user.id, body: { newPassword: this.resetPassword } });
      this.resetting.set(null);
      return `Password set for ${user.username}.`;
    });
  }

  /** Runs a change, then reloads the list; shows the outcome either way. */
  private async attempt(change: () => Promise<string | undefined>): Promise<void> {
    this.busy.set(true);
    this.problem.set(null);
    this.notice.set(null);
    try {
      const notice = await change();
      this.notice.set(notice ?? null);
    } catch (error) {
      this.problem.set(problemMessage(error));
    }
    try {
      if (this.session.user()?.instanceAdmin) {
        this.users.set(await this.api.invoke(listUsers));
      }
    } catch (error) {
      this.problem.set(problemMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
