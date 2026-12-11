import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { Api } from '../api/api';
import { createHousehold } from '../api/fn/households/create-household';
import { listOwnJoinRequests } from '../api/fn/households/list-own-join-requests';
import { requestToJoin } from '../api/fn/households/request-to-join';
import { searchHouseholds } from '../api/fn/households/search-households';
import { HouseholdSearchResult } from '../api/models/household-search-result';
import { MyJoinRequest } from '../api/models/my-join-request';
import { HouseholdsStore } from '../core/households-store';
import { problemMessage } from '../core/problem';
import { Session } from '../core/session';

const ROLE_NAMES = { OWNER: 'Owner', MAINTAINER: 'Maintainer', MEMBER: 'Member' } as const;

/** Starting page: the user's households, and the ways into a new one. */
@Component({
  selector: 'app-home',
  imports: [FormsModule, RouterLink],
  template: `
    <section class="card wide">
      <h1>Hello, {{ session.user()?.displayName }}</h1>
      @if (problem(); as message) {
        <p class="message problem" role="alert">{{ message }}</p>
      }
      @if (notice(); as message) {
        <p class="message ok" role="status">{{ message }}</p>
      }

      <h2>Your households</h2>
      @if (store.households().length === 0) {
        <p class="muted">You are not in a household yet. Create one, or ask to join one below.</p>
      }
      <ul class="rows">
        @for (household of store.households(); track household.id) {
          <li class="row">
            <a [routerLink]="['/households', household.id]"><strong>{{ household.name }}</strong></a>
            <span class="muted">{{ roleNames[household.role] }}</span>
          </li>
        }
        @for (request of requests(); track request.id) {
          <li class="row">
            <span>{{ request.householdName }}</span>
            <span class="muted">Waiting for an answer</span>
          </li>
        }
      </ul>

      <h2>Create a household</h2>
      <form (ngSubmit)="create()">
        <label class="field">
          <span>Name</span>
          <input type="text" name="householdName" maxlength="60" required [(ngModel)]="newName" />
        </label>
        <button class="button" type="submit">Create household</button>
      </form>

      <h2>Join a household</h2>
      <form (ngSubmit)="search()">
        <label class="field">
          <span>Household name</span>
          <input type="text" name="searchName" required [(ngModel)]="searchName" />
          <span class="hint">Enter the exact name. Households that chose not to be found do not appear.</span>
        </label>
        <button class="button secondary" type="submit">Find</button>
      </form>
      @if (results(); as found) {
        @if (found.length === 0) {
          <p class="muted">No household with that name can be found.</p>
        }
        <ul class="rows">
          @for (result of found; track result.id) {
            <li class="row">
              <span><strong>{{ result.name }}</strong> <span class="muted"> · owner {{ result.ownerName }}</span></span>
              @if (result.member) {
                <span class="muted">You are a member</span>
              } @else if (result.requested) {
                <span class="muted">Waiting for an answer</span>
              } @else {
                <button type="button" class="button" (click)="join(result)">Ask to join</button>
              }
            </li>
          }
        </ul>
      }
    </section>
  `,
})
export class Home {
  protected readonly session = inject(Session);
  protected readonly store = inject(HouseholdsStore);
  private readonly api = inject(Api);
  private readonly router = inject(Router);

  protected readonly roleNames = ROLE_NAMES;
  protected newName = '';
  protected searchName = '';
  protected readonly results = signal<HouseholdSearchResult[] | null>(null);
  protected readonly requests = signal<MyJoinRequest[]>([]);
  protected readonly problem = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  constructor() {
    void this.attempt(async () => undefined);
  }

  protected create(): Promise<void> {
    return this.attempt(async () => {
      const created = await this.api.invoke(createHousehold, { body: { name: this.newName } });
      await this.store.refresh();
      await this.router.navigate(['/households', created.id]);
    });
  }

  protected search(): Promise<void> {
    return this.attempt(async () => {
      this.results.set(await this.api.invoke(searchHouseholds, { name: this.searchName }));
    });
  }

  protected join(result: HouseholdSearchResult): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(requestToJoin, { householdId: result.id });
      this.notice.set(`Asked to join ${result.name}. Its owner or a maintainer will answer.`);
      this.results.set(await this.api.invoke(searchHouseholds, { name: this.searchName }));
    });
  }

  private async attempt(action: () => Promise<void>): Promise<void> {
    this.problem.set(null);
    this.notice.set(null);
    try {
      await action();
      this.requests.set(await this.api.invoke(listOwnJoinRequests));
    } catch (error) {
      this.problem.set(problemMessage(error));
    }
  }
}
