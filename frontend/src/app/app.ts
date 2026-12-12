import { Component, effect, inject } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { HouseholdsStore } from './core/households-store';
import { Session } from './core/session';

@Component({
  selector: 'app-root',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  protected readonly session = inject(Session);
  protected readonly store = inject(HouseholdsStore);
  private readonly router = inject(Router);

  constructor() {
    // Whoever is signed in decides which households the bar offers.
    effect(() => {
      if (this.session.user()) {
        void this.store.refresh();
      } else {
        this.store.clear();
      }
    });
    // Notifications arrive through other people's actions; look again on every page change.
    this.router.events.subscribe((event) => {
      if (event instanceof NavigationEnd && this.session.user()) {
        void this.store.refresh();
      }
    });
  }

  /** The kiosk fills the screen by itself: no application bar, no footer. */
  protected bare(): boolean {
    return /^\/(kiosk|k\/)/.test(this.router.url);
  }

  /** The household being viewed, taken from the address. */
  protected currentHousehold(): string {
    return /^\/households\/([^/?]+)/.exec(this.router.url)?.[1] ?? '';
  }

  protected switchHousehold(id: string): void {
    void this.router.navigateByUrl(id ? `/households/${id}` : '/');
  }

  protected async signOut(): Promise<void> {
    await this.session.logout();
    await this.router.navigateByUrl('/login');
  }
}
