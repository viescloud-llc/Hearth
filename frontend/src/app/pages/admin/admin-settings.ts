import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { Api } from '../../api/api';
import { getInstanceSettings } from '../../api/fn/admin/get-instance-settings';
import { updateInstanceSettings } from '../../api/fn/admin/update-instance-settings';
import { SettingsView } from '../../api/models/settings-view';
import { problemMessage } from '../../core/problem';
import { Session } from '../../core/session';

@Component({
  selector: 'app-admin-settings',
  imports: [FormsModule],
  template: `
    <section class="card wide">
      <h1>Instance settings</h1>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      @if (saved()) {
        <p class="message ok" role="status">Settings saved.</p>
      }
      @if (settings(); as current) {
        <form (ngSubmit)="save()">
          <h2>Address</h2>
          @if (baseUrlWarning(); as warning) {
            <p class="message warning" role="status">{{ warning }}</p>
          }
          <label class="field">
            <span>Base URL</span>
            <input type="url" name="baseUrl" placeholder="https://hearth.example.org" [ngModel]="baseUrl()" (ngModelChange)="baseUrl.set($event)" />
            <span class="hint">
              The public address of this instance. Used for the Google sign-in return address and for links.
            </span>
          </label>

          <h2>Google</h2>
          <label class="field">
            <span>OAuth client ID</span>
            <input type="text" name="googleClientId" autocomplete="off" [(ngModel)]="googleClientId" />
          </label>
          <label class="field">
            <span>OAuth client secret</span>
            <input type="password" name="googleClientSecret" autocomplete="off" [(ngModel)]="googleClientSecret"
              [placeholder]="current.googleClientSecretSet ? 'Stored. Leave empty to keep it.' : ''" />
            <span class="hint">The stored secret is never shown again.</span>
          </label>
          @if (current.googleClientSecretSet) {
            <label class="field inline">
              <input type="checkbox" name="clearSecret" [(ngModel)]="clearGoogleClientSecret" />
              <span>Remove the stored client secret</span>
            </label>
          }

          <h2>Accounts</h2>
          <label class="field inline">
            <input type="checkbox" name="registrationEnabled" [(ngModel)]="registrationEnabled" />
            <span>Let anyone who can reach this instance create their own account</span>
          </label>

          <button class="button" type="submit" [disabled]="busy()">Save</button>
        </form>
      } @else if (!problem()) {
        <p class="muted">Loading…</p>
      }
    </section>
  `,
})
export class AdminSettings {
  private readonly api = inject(Api);
  private readonly session = inject(Session);

  protected readonly settings = signal<SettingsView | null>(null);
  protected readonly baseUrl = signal('');
  protected googleClientId = '';
  protected googleClientSecret = '';
  protected clearGoogleClientSecret = false;
  protected registrationEnabled = false;
  protected readonly problem = signal<string | null>(null);
  protected readonly saved = signal(false);
  protected readonly busy = signal(false);

  /** Explains a pre-filled address, or warns when the saved one is not the one in use. */
  protected readonly baseUrlWarning = computed(() => {
    const current = this.settings();
    if (!current) {
      return null;
    }
    if (!current.baseUrl) {
      return `No base URL is saved yet. It has been filled in with the address you are using, ${current.detectedBaseUrl}. Check it and save.`;
    }
    if (this.baseUrl() !== current.detectedBaseUrl) {
      return `You are using ${current.detectedBaseUrl}, which is not the base URL. Links and Google sign-in use the base URL.`;
    }
    return null;
  });

  constructor() {
    this.api.invoke(getInstanceSettings).then(
      (settings) => this.show(settings),
      (error) => this.problem.set(problemMessage(error)),
    );
  }

  protected async save(): Promise<void> {
    this.busy.set(true);
    this.problem.set(null);
    this.saved.set(false);
    try {
      const secret = this.clearGoogleClientSecret ? '' : this.googleClientSecret || undefined;
      const settings = await this.api.invoke(updateInstanceSettings, {
        body: {
          baseUrl: this.baseUrl(),
          googleClientId: this.googleClientId,
          googleClientSecret: secret,
          registrationEnabled: this.registrationEnabled,
        },
      });
      this.show(settings);
      this.saved.set(true);
      // The sign-in page reads the registration switch from the instance status.
      await this.session.load();
    } catch (error) {
      this.problem.set(problemMessage(error));
    } finally {
      this.busy.set(false);
    }
  }

  private show(settings: SettingsView): void {
    this.settings.set(settings);
    this.baseUrl.set(settings.baseUrl ?? settings.detectedBaseUrl);
    this.googleClientId = settings.googleClientId ?? '';
    this.googleClientSecret = '';
    this.clearGoogleClientSecret = false;
    this.registrationEnabled = settings.registrationEnabled;
  }
}
