import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';

import { Api } from '../api/api';
import { getCurrentUser } from '../api/fn/auth/get-current-user';
import { login } from '../api/fn/auth/login';
import { logout } from '../api/fn/auth/logout';
import { completeSetup } from '../api/fn/instance/complete-setup';
import { getStatus } from '../api/fn/instance/get-status';
import { register } from '../api/fn/instance/register';
import { InstanceStatus } from '../api/models/instance-status';
import { NewAccountRequest } from '../api/models/new-account-request';
import { UserAccount } from '../api/models/user-account';

/** What the application knows about the instance and about who is signed in. */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly api = inject(Api);

  /** Absent when the server could not be reached at startup. */
  readonly status = signal<InstanceStatus | null>(null);
  readonly user = signal<UserAccount | null>(null);

  /** Called once before the first page is shown. */
  async load(): Promise<void> {
    try {
      this.status.set(await this.api.invoke(getStatus));
    } catch {
      this.status.set(null);
      return;
    }
    await this.refreshUser();
  }

  async refreshUser(): Promise<void> {
    try {
      this.user.set(await this.api.invoke(getCurrentUser));
    } catch (error) {
      if (error instanceof HttpErrorResponse && error.status === 401) {
        this.user.set(null);
      } else {
        throw error;
      }
    }
  }

  async completeSetup(setupCode: string, account: NewAccountRequest): Promise<void> {
    this.user.set(await this.api.invoke(completeSetup, { body: { setupCode, account } }));
    this.status.set(await this.api.invoke(getStatus));
  }

  async login(username: string, password: string): Promise<void> {
    this.user.set(await this.api.invoke(login, { body: { username, password } }));
  }

  async register(account: NewAccountRequest): Promise<void> {
    this.user.set(await this.api.invoke(register, { body: account }));
  }

  async logout(): Promise<void> {
    await this.api.invoke(logout);
    this.user.set(null);
    // Signing out discards the CSRF token; reading the status again fetches a fresh one,
    // so the next sign-in on this page is accepted.
    await this.load();
  }
}
