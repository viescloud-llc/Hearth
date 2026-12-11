import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { problemMessage } from '../core/problem';
import { Session } from '../core/session';
import { AccountFields } from './account-fields';

/** Self-registration. Reachable only while the instance admin has registration switched on. */
@Component({
  selector: 'app-register',
  imports: [FormsModule, RouterLink, AccountFields],
  template: `
    <section class="card">
      <h1>Create an account</h1>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      <form (ngSubmit)="submit()">
        <app-account-fields [(username)]="username" [(displayName)]="displayName" [(password)]="password" />
        <button class="button" type="submit" [disabled]="busy()">Create account</button>
      </form>
      <p><a routerLink="/login">I already have an account</a></p>
    </section>
  `,
})
export class Register {
  private readonly session = inject(Session);
  private readonly router = inject(Router);

  protected readonly username = signal('');
  protected readonly displayName = signal('');
  protected readonly password = signal('');
  protected readonly problem = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected async submit(): Promise<void> {
    this.busy.set(true);
    this.problem.set(null);
    try {
      await this.session.register({
        username: this.username(),
        displayName: this.displayName(),
        password: this.password(),
      });
      await this.router.navigateByUrl('/');
    } catch (error) {
      this.problem.set(problemMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
