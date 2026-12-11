import { Component, model } from '@angular/core';
import { FormsModule } from '@angular/forms';

/** The username, name and password inputs shared by setup, registration and user creation. */
@Component({
  selector: 'app-account-fields',
  imports: [FormsModule],
  template: `
    <label class="field">
      <span>Username</span>
      <input type="text" name="username" autocomplete="username" autocapitalize="none" required [(ngModel)]="username" />
      <span class="hint">3 to 32 letters, digits, dots, dashes or underscores.</span>
    </label>
    <label class="field">
      <span>Name shown to others</span>
      <input type="text" name="displayName" autocomplete="name" [(ngModel)]="displayName" />
    </label>
    <label class="field">
      <span>Password</span>
      <input type="password" name="password" autocomplete="new-password" required [(ngModel)]="password" />
      <span class="hint">8 to 72 characters.</span>
    </label>
  `,
})
export class AccountFields {
  readonly username = model('');
  readonly displayName = model('');
  readonly password = model('');
}
