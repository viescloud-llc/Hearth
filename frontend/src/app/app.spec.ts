import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';

import { provideApiConfiguration } from './api/api-configuration';
import { App } from './app';
import { routes } from './app.routes';
import { Session } from './core/session';

const STATUS = { name: 'Hearth', version: '1.2.3', setupRequired: false, registrationEnabled: false, googleConfigured: false };
const ADMIN = { id: 'u1', username: 'admin', displayName: 'Admin', instanceAdmin: true };
const MEMBER = { id: 'u2', username: 'alex', displayName: 'Alex', instanceAdmin: false };

describe('App', () => {
  let http: HttpTestingController;
  let router: Router;

  /** Starts the application as the server would answer on page load. */
  async function start(status: object | null, user: object | null, url: string) {
    const loading = TestBed.inject(Session).load();
    const statusCall = http.expectOne('/api/status');
    if (status) {
      statusCall.flush(status);
      await new Promise((resolve) => setTimeout(resolve));
      const me = http.expectOne('/api/auth/me');
      if (user) {
        me.flush(user);
      } else {
        me.flush(null, { status: 401, statusText: 'Unauthorized' });
      }
    } else {
      statusCall.error(new ProgressEvent('error'));
    }
    await loading;
    const fixture = TestBed.createComponent(App);
    await router.navigateByUrl(url);
    await settle();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  /** Answers the background calls a signed-in page makes, until none are left. */
  async function settle() {
    for (let round = 0; round < 5; round++) {
      await new Promise((resolve) => setTimeout(resolve));
      for (const call of http.match(() => true)) {
        call.flush([]);
      }
    }
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter(routes, withComponentInputBinding()), provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  it('sends everyone to the wizard until the instance is set up', async () => {
    const page = await start({ ...STATUS, setupRequired: true }, null, '/account');
    expect(router.url).toBe('/setup');
    expect(page.textContent).toContain('Set up Hearth');
  });

  it('hides the wizard once the instance is set up', async () => {
    await start(STATUS, null, '/setup');
    expect(router.url).toBe('/login');
  });

  it('asks signed-out visitors to sign in, without a registration link while registration is off', async () => {
    const page = await start(STATUS, null, '/');
    expect(router.url).toBe('/login');
    expect(page.textContent).not.toContain('Create an account');
    await router.navigateByUrl('/register');
    expect(router.url).toBe('/login');
  });

  it('offers registration while it is switched on', async () => {
    const page = await start({ ...STATUS, registrationEnabled: true }, null, '/login');
    expect(page.textContent).toContain('Create an account');
    await router.navigateByUrl('/register');
    expect(router.url).toBe('/register');
  });

  it('keeps instance administration away from ordinary users', async () => {
    const page = await start(STATUS, MEMBER, '/admin/users');
    expect(router.url).toBe('/');
    expect(page.querySelector('.links')?.textContent).not.toContain('Users');
    expect(page.textContent).toContain('Hello, Alex');
  });

  it('shows instance administration to instance admins', async () => {
    const page = await start(STATUS, ADMIN, '/');
    expect(page.querySelector('.links')?.textContent).toContain('Instance');
    expect(page.querySelector('.links')?.textContent).toContain('Users');
  });

  it('says so when the server cannot be reached', async () => {
    const page = await start(null, null, '/');
    expect(page.textContent).toContain('cannot be reached');
  });

  it('shows the server message when signing in fails', async () => {
    const page = await start(STATUS, null, '/login');
    (page.querySelector('button[type=submit]') as HTMLButtonElement).click();
    http
      .expectOne('/api/auth/login')
      .flush({ detail: 'The username or password is not correct.' }, { status: 401, statusText: 'Unauthorized' });
    await new Promise((resolve) => setTimeout(resolve));
    expect(page.querySelector('[role=alert]')?.textContent).toContain('not correct');
  });
});
