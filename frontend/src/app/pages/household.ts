import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { Api } from '../api/api';
import { addMember } from '../api/fn/households/add-member';
import { createProfile } from '../api/fn/households/create-profile';
import { decideJoinRequest } from '../api/fn/households/decide-join-request';
import { deleteHousehold } from '../api/fn/households/delete-household';
import { getHousehold } from '../api/fn/households/get-household';
import { linkProfile } from '../api/fn/households/link-profile';
import { approveKioskDevice } from '../api/fn/kiosk-management/approve-kiosk-device';
import { createKioskLink } from '../api/fn/kiosk-management/create-kiosk-link';
import { listKioskLinks } from '../api/fn/kiosk-management/list-kiosk-links';
import { revokeKioskDevice } from '../api/fn/kiosk-management/revoke-kiosk-device';
import { revokeKioskLink } from '../api/fn/kiosk-management/revoke-kiosk-link';
import { listHouseholdCalendars } from '../api/fn/sharing/list-household-calendars';
import { HouseholdCalendar } from '../api/models/household-calendar';
import { listJoinRequests } from '../api/fn/households/list-join-requests';
import { removeProfile } from '../api/fn/households/remove-profile';
import { removeProfilePin } from '../api/fn/households/remove-profile-pin';
import { setKioskUnlock } from '../api/fn/households/set-kiosk-unlock';
import { setProfilePin } from '../api/fn/households/set-profile-pin';
import { setProfileRole } from '../api/fn/households/set-profile-role';
import { transferOwnership } from '../api/fn/households/transfer-ownership';
import { updateHousehold } from '../api/fn/households/update-household';
import { updateProfile } from '../api/fn/households/update-profile';
import { HouseholdDetail } from '../api/models/household-detail';
import { JoinRequestView } from '../api/models/join-request-view';
import { KioskDevice } from '../api/models/kiosk-device';
import { KioskLink } from '../api/models/kiosk-link';
import { ProfileView } from '../api/models/profile-view';
import { HouseholdsStore } from '../core/households-store';
import { problemMessage } from '../core/problem';
import { WhenPipe } from '../core/when.pipe';

const ROLE_NAMES = { OWNER: 'Owner', MAINTAINER: 'Maintainer', MEMBER: 'Member' } as const;

/** Colours offered for profiles; all readable with white text. */
const COLOURS = ['#c2552d', '#2e7d4f', '#2f6fb3', '#8a4fb0', '#b8860b', '#c2417a', '#2a8c8c', '#6b6b6b'];

type Editing = { id: string | null; displayName: string; colour: string; avatar: string };

/** One household: its people, and the management the viewer's role allows. */
@Component({
  selector: 'app-household',
  imports: [FormsModule, NgTemplateOutlet, RouterLink, WhenPipe],
  styles: `
    .person {
      display: flex;
      align-items: center;
      gap: var(--hearth-space-1);
    }

    .avatar {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 2.5rem;
      height: 2.5rem;
      border-radius: 50%;
      color: #fff;
      font-weight: 700;
    }

    .dot {
      display: inline-block;
      width: 0.75rem;
      height: 0.75rem;
      margin-right: 0.5rem;
      border-radius: 50%;
    }

    .devices {
      flex-basis: 100%;
      margin: 0;
      padding: 0 0 0 var(--hearth-space-2);
      list-style: none;
    }

    .devices li {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: var(--hearth-space-1);
      padding: 0.25rem 0;
    }

    .link {
      word-break: break-all;
      user-select: all;
    }

    .panel {
      flex-basis: 100%;
      padding: var(--hearth-space-2) 0;
    }

    .swatches {
      display: flex;
      flex-wrap: wrap;
      gap: var(--hearth-space-1);
    }

    .swatch {
      width: var(--hearth-touch-target);
      height: var(--hearth-touch-target);
      border: 3px solid transparent;
      border-radius: 50%;
      cursor: pointer;

      &.chosen {
        border-color: var(--hearth-color-text);
      }
    }
  `,
  template: `
    @if (problem(); as message) {
      <section class="card wide"><p class="message problem" role="alert">{{ message }}</p></section>
    }
    @if (household(); as home) {
      <section class="card wide">
        <h1>{{ home.name }}</h1>
        <p class="muted">You are {{ roleNames[home.role] === 'Owner' ? 'the owner' : 'a ' + roleNames[home.role].toLowerCase() }}.</p>
        @if (notice(); as message) {
          <p class="message ok" role="status">{{ message }}</p>
        }
        <p><a class="button" [routerLink]="['/households', home.id, 'calendar']">Open the family calendar</a></p>

        <h2>People</h2>
        <ul class="rows">
          @for (profile of home.profiles; track profile.id) {
            <li class="row">
              <span class="person">
                <span class="avatar" [style.background]="profile.colour">{{ profile.avatar || profile.displayName.charAt(0).toUpperCase() }}</span>
                <span>
                  <strong>{{ profile.displayName }}</strong>
                  <span class="muted">
                    · {{ profile.username ?? 'no login' }}
                    @if (profile.role !== 'MEMBER') {
                      · {{ roleNames[profile.role] }}
                    }
                  </span>
                </span>
              </span>
              <span class="actions">
                @if (canEdit(profile)) {
                  <button type="button" class="button secondary" (click)="startEdit(profile)">Edit</button>
                  <button type="button" class="button secondary" (click)="pinFor.set(profile.id); newPin = ''">Kiosk PIN</button>
                }
                @if (manages() && !profile.userId) {
                  <button type="button" class="button secondary" (click)="linking.set(profile.id); username = ''">Link to a user</button>
                }
                @if (owns() && profile.userId && profile.role === 'MEMBER') {
                  <button type="button" class="button secondary" (click)="setRole(profile, 'MAINTAINER')">Make maintainer</button>
                }
                @if (owns() && profile.role === 'MAINTAINER') {
                  <button type="button" class="button secondary" (click)="setRole(profile, 'MEMBER')">Remove maintainer role</button>
                  <button type="button" class="button secondary" (click)="confirming.set('transfer:' + profile.id)">Make owner</button>
                }
                @if (canRemove(profile)) {
                  <button type="button" class="button danger" (click)="confirming.set('remove:' + profile.id)">
                    {{ profile.id === home.profileId ? 'Leave' : 'Remove' }}
                  </button>
                }
              </span>

              @if (editing()?.id === profile.id) {
                <form class="panel" (ngSubmit)="saveProfile()">
                  <ng-container *ngTemplateOutlet="profileFields" />
                  <button class="button" type="submit">Save</button>
                  <button class="button secondary" type="button" (click)="editing.set(null)">Cancel</button>
                </form>
              }
              @if (pinFor() === profile.id) {
                <div class="panel">
                  <p class="muted">
                    A PIN of 4 to 8 digits, asked for when {{ profile.id === home.profileId ? 'you pick your' : 'this' }} profile
                    {{ profile.id === home.profileId ? '' : 'is picked' }} on a kiosk screen. It is separate from any password.
                    {{ profile.hasPin ? 'A PIN is set.' : 'No PIN is set, so picking the profile is enough.' }}
                  </p>
                  @if (profile.pinLocked) {
                    <p class="message warning">
                      This PIN stopped working after too many wrong attempts. Setting a new one here makes it work again.
                    </p>
                  }
                  <form (ngSubmit)="savePin(profile)">
                    <label class="field">
                      <span>{{ profile.hasPin ? 'New PIN' : 'PIN' }}</span>
                      <input type="password" name="newPin" inputmode="numeric" pattern="[0-9]*" maxlength="8" autocomplete="off" required [(ngModel)]="newPin" />
                    </label>
                    <button class="button" type="submit">{{ profile.hasPin ? 'Change PIN' : 'Set PIN' }}</button>
                    @if (profile.hasPin) {
                      <button class="button danger" type="button" (click)="removePin(profile)">Remove PIN</button>
                    }
                    <button class="button secondary" type="button" (click)="pinFor.set(null)">Close</button>
                  </form>
                  @if (profile.id === home.profileId && profile.hasPin) {
                    <label class="field inline">
                      <input type="checkbox" name="kioskUnlock" [checked]="profile.kioskUnlock" (change)="setUnlock(profile, $any($event.target).checked)" />
                      <span>Let my PIN also show my own, unshared calendars on this household's kiosk screens</span>
                    </label>
                    <p class="muted">
                      Off by default. When on, your PIN on a paired screen shows and edits your own calendars for a short
                      while. It never reaches connections, sharing, passwords or household settings.
                    </p>
                  }
                </div>
              }
              @if (linking() === profile.id) {
                <form class="panel" (ngSubmit)="link(profile)">
                  <label class="field">
                    <span>Username of the person who is {{ profile.displayName }}</span>
                    <input type="text" name="linkUsername" autocapitalize="none" required [(ngModel)]="username" />
                    <span class="hint">The exact username. The profile keeps its name and colour.</span>
                  </label>
                  <button class="button" type="submit">Link</button>
                  <button class="button secondary" type="button" (click)="linking.set(null)">Cancel</button>
                </form>
              }
              @if (confirming() === 'remove:' + profile.id) {
                <div class="panel">
                  <p>
                    {{ profile.id === home.profileId ? 'Leave ' + home.name + '?' : 'Remove ' + profile.displayName + ' from ' + home.name + '?' }}
                    Anything shared with this household through that membership stops being shared.
                  </p>
                  <button class="button danger" type="button" (click)="remove(profile)">Yes, {{ profile.id === home.profileId ? 'leave' : 'remove' }}</button>
                  <button class="button secondary" type="button" (click)="confirming.set(null)">Cancel</button>
                </div>
              }
              @if (confirming() === 'transfer:' + profile.id) {
                <div class="panel">
                  <p>Make {{ profile.displayName }} the owner of {{ home.name }}? You will become a maintainer.</p>
                  <button class="button danger" type="button" (click)="transfer(profile)">Yes, transfer ownership</button>
                  <button class="button secondary" type="button" (click)="confirming.set(null)">Cancel</button>
                </div>
              }
            </li>
          }
        </ul>

        <h2>Shared calendars</h2>
        @if (calendars().length === 0) {
          <p class="muted">Nothing is shared with this household yet.</p>
        }
        <ul class="rows">
          @for (calendar of calendars(); track calendar.id) {
            <li class="row">
              <span>
                <span class="dot" [style.background]="calendar.colour ?? 'var(--hearth-color-border)'"></span>
                <strong>{{ calendar.name }}</strong>
                @if (profileName(calendar.taggedProfileId); as about) {
                  <span class="muted"> · about {{ about }}</span>
                }
              </span>
              <span class="muted">
                {{ calendar.householdOwned ? "the household's own" : 'shared by ' + (profileName(calendar.sharedByProfileId) ?? 'a member') }}
                · {{ calendar.permission === 'WRITE' ? 'everyone can change it' : 'view only' }}
              </span>
            </li>
          }
        </ul>
        <p class="muted">Share your own calendars, or connect an account for the household, on the <a routerLink="/connections">Connections</a> page.</p>

        @if (manages()) {
          @if (requests().length > 0) {
            <h2>Asking to join</h2>
            <ul class="rows">
              @for (request of requests(); track request.id) {
                <li class="row">
                  <span><strong>{{ request.displayName }}</strong> <span class="muted"> · {{ request.username }}</span></span>
                  <span class="actions">
                    <button type="button" class="button" (click)="decide(request, true)">Accept</button>
                    <button type="button" class="button secondary" (click)="decide(request, false)">Decline</button>
                  </span>
                </li>
              }
            </ul>
          }

          <h2>Add someone with a login</h2>
          <form (ngSubmit)="add()">
            <label class="field">
              <span>Username</span>
              <input type="text" name="addUsername" autocapitalize="none" required [(ngModel)]="addUsername" />
              <span class="hint">The exact username. They are added straight away and told about it.</span>
            </label>
            <button class="button" type="submit">Add to household</button>
          </form>

          <h2>Add someone without a login</h2>
          <p class="muted">For young children or relatives who will not sign in. They can be linked to a user later.</p>
          @if (editing()?.id === null) {
            <form (ngSubmit)="saveProfile()">
              <ng-container *ngTemplateOutlet="profileFields" />
              <button class="button" type="submit">Add profile</button>
              <button class="button secondary" type="button" (click)="editing.set(null)">Cancel</button>
            </form>
          } @else {
            <button type="button" class="button secondary" (click)="startCreate()">New profile</button>
          }

          <h2>Kiosk screens</h2>
          <p class="muted">
            A kiosk link pairs a shared screen, such as a tablet in the kitchen, with the family calendar. Nobody signs
            in on the screen.
          </p>
          @if (newLink(); as created) {
            <div class="message ok" role="status">
              <p>
                Open this address on the screen to pair it. It is shown only now; whoever has it can pair a screen, so
                treat it like a password.
              </p>
              <p><code class="link">{{ created }}</code></p>
              <button type="button" class="button secondary" (click)="newLink.set(null)">Done</button>
            </div>
          }
          <ul class="rows">
            @for (link of links(); track link.id) {
              <li class="row">
                <span>
                  <strong>{{ link.name }}</strong>
                  <span class="muted"> · {{ link.permission === 'WRITE' ? 'can view and change' : 'view only' }}</span>
                </span>
                <span class="actions">
                  <button type="button" class="button danger" (click)="confirming.set('link:' + link.id)">Revoke link</button>
                </span>
                @if (confirming() === 'link:' + link.id) {
                  <div class="panel">
                    <p>Revoke the link "{{ link.name }}"? Every screen paired through it stops showing the calendar.</p>
                    <button class="button danger" type="button" (click)="revokeLink(link)">Yes, revoke</button>
                    <button class="button secondary" type="button" (click)="confirming.set(null)">Cancel</button>
                  </div>
                }
                <ul class="devices">
                  @for (device of link.devices; track device.id) {
                    <li>
                      <span>
                        {{ device.name }}
                        <span class="muted">
                          · {{ device.state === 'PENDING' ? 'waiting for approval' : device.lastSeenAt ? 'last seen ' + (device.lastSeenAt | when: 'dateTime') : 'paired' }}
                        </span>
                      </span>
                      <span class="actions">
                        @if (device.state === 'PENDING') {
                          <button type="button" class="button" (click)="approveDevice(device)">Approve</button>
                        }
                        <button type="button" class="button secondary" (click)="revokeDevice(device)">
                          {{ device.state === 'PENDING' ? 'Refuse' : 'Remove screen' }}
                        </button>
                      </span>
                    </li>
                  } @empty {
                    <li class="muted">No screen has used this link yet.</li>
                  }
                </ul>
              </li>
            }
          </ul>
          <form (ngSubmit)="createLink()">
            <label class="field">
              <span>Name for a new link</span>
              <input type="text" name="linkName" maxlength="60" placeholder="Kitchen" required [(ngModel)]="linkName" />
            </label>
            <label class="field">
              <span>The screen may</span>
              <select name="linkPermission" [(ngModel)]="linkPermission">
                <option value="READ">View the calendar</option>
                <option value="WRITE">View and change the calendar</option>
              </select>
            </label>
            <button class="button" type="submit">Create kiosk link</button>
          </form>

          <h2>Household settings</h2>
          <form (ngSubmit)="saveSettings()">
            <label class="field">
              <span>Name</span>
              <input type="text" name="householdName" maxlength="60" required [(ngModel)]="name" />
            </label>
            <label class="field inline">
              <input type="checkbox" name="discoverable" [(ngModel)]="discoverable" />
              <span>People can find this household by its exact name and ask to join</span>
            </label>
            <button class="button" type="submit">Save settings</button>
          </form>
        }

        @if (owns()) {
          <h2>Delete household</h2>
          @if (confirming() === 'delete') {
            <p>Delete {{ home.name }} for everyone? This cannot be undone.</p>
            <button class="button danger" type="button" (click)="deleteHousehold()">Yes, delete it</button>
            <button class="button secondary" type="button" (click)="confirming.set(null)">Cancel</button>
          } @else {
            <button type="button" class="button danger" (click)="confirming.set('delete')">Delete this household</button>
          }
        }
      </section>
    }

    <ng-template #profileFields>
      @if (editing(); as draft) {
        <label class="field">
          <span>Name</span>
          <input type="text" name="profileName" maxlength="60" required [(ngModel)]="draft.displayName" />
        </label>
        <label class="field">
          <span>Avatar</span>
          <input type="text" name="profileAvatar" maxlength="8" [(ngModel)]="draft.avatar" />
          <span class="hint">Optional. An emoji or initials; otherwise the first letter of the name is used.</span>
        </label>
        <div class="field">
          <span>Colour</span>
          <span class="swatches">
            @for (colour of colours; track colour) {
              <button type="button" class="swatch" [class.chosen]="draft.colour === colour" [style.background]="colour"
                [attr.aria-label]="'Colour ' + colour" [attr.aria-pressed]="draft.colour === colour" (click)="draft.colour = colour"></button>
            }
          </span>
        </div>
      }
    </ng-template>
  `,
})
export class Household {
  /** Route parameter. */
  readonly id = input.required<string>();

  private readonly api = inject(Api);
  private readonly store = inject(HouseholdsStore);
  private readonly router = inject(Router);

  protected readonly roleNames = ROLE_NAMES;
  protected readonly colours = COLOURS;

  protected readonly household = signal<HouseholdDetail | null>(null);
  protected readonly requests = signal<JoinRequestView[]>([]);
  protected readonly calendars = signal<HouseholdCalendar[]>([]);
  protected readonly links = signal<KioskLink[]>([]);
  /** The full address of a link just created; it cannot be shown again later. */
  protected readonly newLink = signal<string | null>(null);
  protected linkName = '';
  protected linkPermission: 'READ' | 'WRITE' = 'READ';
  protected readonly problem = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  protected readonly manages = computed(() => this.household()?.role !== 'MEMBER');
  protected readonly owns = computed(() => this.household()?.role === 'OWNER');

  protected readonly editing = signal<Editing | null>(null);
  protected readonly linking = signal<string | null>(null);
  /** The profile whose kiosk PIN panel is open. */
  protected readonly pinFor = signal<string | null>(null);
  protected newPin = '';
  protected readonly confirming = signal<string | null>(null);
  protected username = '';
  protected addUsername = '';
  protected name = '';
  protected discoverable = true;

  constructor() {
    effect(() => {
      this.id();
      this.household.set(null);
      void this.attempt(async () => undefined);
    });
  }

  protected profileName(profileId: string | undefined | null): string | undefined {
    return this.household()?.profiles.find((profile) => profile.id === profileId)?.displayName;
  }

  protected canEdit(profile: ProfileView): boolean {
    return profile.id === this.household()?.profileId || (this.manages() && !profile.userId);
  }

  protected canRemove(profile: ProfileView): boolean {
    if (profile.role === 'OWNER') {
      return false;
    }
    if (profile.id === this.household()?.profileId) {
      return true;
    }
    return profile.role === 'MAINTAINER' ? this.owns() : this.manages();
  }

  protected startEdit(profile: ProfileView): void {
    this.editing.set({ id: profile.id, displayName: profile.displayName, colour: profile.colour, avatar: profile.avatar ?? '' });
  }

  protected startCreate(): void {
    const used = this.household()?.profiles.length ?? 0;
    this.editing.set({ id: null, displayName: '', colour: COLOURS[used % COLOURS.length], avatar: '' });
  }

  protected saveProfile(): Promise<void> {
    const draft = this.editing();
    if (!draft) {
      return Promise.resolve();
    }
    const body = { displayName: draft.displayName, colour: draft.colour, avatar: draft.avatar };
    return this.attempt(async () => {
      if (draft.id) {
        await this.api.invoke(updateProfile, { householdId: this.id(), profileId: draft.id, body });
      } else {
        await this.api.invoke(createProfile, { householdId: this.id(), body });
      }
      this.editing.set(null);
    });
  }

  protected add(): Promise<void> {
    return this.attempt(async () => {
      const added = await this.api.invoke(addMember, { householdId: this.id(), body: { username: this.addUsername } });
      this.addUsername = '';
      this.notice.set(`${added.displayName} was added.`);
    });
  }

  protected link(profile: ProfileView): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(linkProfile, { householdId: this.id(), profileId: profile.id, body: { username: this.username } });
      this.linking.set(null);
      this.notice.set(`${profile.displayName} is now linked to ${this.username}.`);
    });
  }

  protected setRole(profile: ProfileView, role: 'MAINTAINER' | 'MEMBER'): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(setProfileRole, { householdId: this.id(), profileId: profile.id, body: { role } });
    });
  }

  protected transfer(profile: ProfileView): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(transferOwnership, { householdId: this.id(), body: { profileId: profile.id } });
      this.confirming.set(null);
      this.notice.set(`${profile.displayName} is now the owner.`);
    });
  }

  protected async remove(profile: ProfileView): Promise<void> {
    const leaving = profile.id === this.household()?.profileId;
    await this.attempt(async () => {
      await this.api.invoke(removeProfile, { householdId: this.id(), profileId: profile.id });
      this.confirming.set(null);
      if (leaving) {
        await this.leavePage();
      }
    }, !leaving);
  }

  protected decide(request: JoinRequestView, accept: boolean): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(decideJoinRequest, { householdId: this.id(), requestId: request.id, body: { accept } });
    });
  }

  protected saveSettings(): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(updateHousehold, { householdId: this.id(), body: { name: this.name, discoverable: this.discoverable } });
      this.notice.set('Settings saved.');
    });
  }

  protected savePin(profile: ProfileView): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(setProfilePin, { householdId: this.id(), profileId: profile.id, body: { pin: this.newPin } });
      this.newPin = '';
      this.notice.set(`The kiosk PIN for ${profile.displayName} is set.`);
    });
  }

  protected removePin(profile: ProfileView): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(removeProfilePin, { householdId: this.id(), profileId: profile.id });
      this.notice.set(`The kiosk PIN for ${profile.displayName} was removed.`);
    });
  }

  protected setUnlock(profile: ProfileView, enabled: boolean): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(setKioskUnlock, { householdId: this.id(), profileId: profile.id, body: { enabled } });
    });
  }

  protected createLink(): Promise<void> {
    return this.attempt(async () => {
      const created = await this.api.invoke(createKioskLink, {
        householdId: this.id(),
        body: { name: this.linkName, permission: this.linkPermission },
      });
      // Built from the address in use, so it works however this instance is reached.
      this.newLink.set(`${window.location.origin}/k/${created.token}`);
      this.linkName = '';
    });
  }

  protected revokeLink(link: KioskLink): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(revokeKioskLink, { householdId: this.id(), linkId: link.id });
      this.confirming.set(null);
    });
  }

  protected approveDevice(device: KioskDevice): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(approveKioskDevice, { householdId: this.id(), deviceId: device.id });
    });
  }

  protected revokeDevice(device: KioskDevice): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(revokeKioskDevice, { householdId: this.id(), deviceId: device.id });
    });
  }

  protected deleteHousehold(): Promise<void> {
    return this.attempt(async () => {
      await this.api.invoke(deleteHousehold, { householdId: this.id() });
      await this.leavePage();
    }, false);
  }

  private async leavePage(): Promise<void> {
    await this.store.refresh();
    await this.router.navigateByUrl('/');
  }

  /** Runs a change and then, unless told otherwise, reloads the household. */
  private async attempt(change: () => Promise<void>, reload = true): Promise<void> {
    this.problem.set(null);
    this.notice.set(null);
    try {
      await change();
    } catch (error) {
      this.problem.set(problemMessage(error));
    }
    if (!reload) {
      return;
    }
    try {
      const home = await this.api.invoke(getHousehold, { householdId: this.id() });
      this.household.set(home);
      this.name = home.name;
      this.discoverable = home.discoverable;
      this.requests.set(home.role === 'MEMBER' ? [] : await this.api.invoke(listJoinRequests, { householdId: this.id() }));
      this.calendars.set(await this.api.invoke(listHouseholdCalendars, { householdId: this.id() }));
      this.links.set(home.role === 'MEMBER' ? [] : await this.api.invoke(listKioskLinks, { householdId: this.id() }));
      await this.store.refresh();
    } catch (error) {
      this.household.set(null);
      this.problem.set(problemMessage(error));
    }
  }
}
