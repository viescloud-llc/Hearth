import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { problemMessage } from '../core/problem';
import { Session } from '../core/session';

@Component({
  selector: 'app-login',
  imports: [FormsModule, RouterLink],
  template: `
    <section class="card">
      <h1>Sign in</h1>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      <form (ngSubmit)="submit()">
        <label class="field">
          <span>Username</span>
          <input type="text" name="username" autocomplete="username" autocapitalize="none" required [(ngModel)]="username" />
        </label>
        <label class="field">
          <span>Password</span>
          <input type="password" name="password" autocomplete="current-password" required [(ngModel)]="password" />
        </label>
        <button class="button" type="submit" [disabled]="busy()">Sign in</button>
      </form>
      @if (session.status()?.registrationEnabled) {
        <p><a routerLink="/register">Create an account</a></p>
      }
    </section>
  `,
})
export class Login {
  protected readonly session = inject(Session);
  private readonly router = inject(Router);

  protected username = '';
  protected password = '';
  protected readonly problem = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected async submit(): Promise<void> {
    this.busy.set(true);
    this.problem.set(null);
    try {
      await this.session.login(this.username, this.password);
      await this.router.navigateByUrl('/');
    } catch (error) {
      this.problem.set(problemMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
