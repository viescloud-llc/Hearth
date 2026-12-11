import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Session } from './session';

/** Until the instance is set up, the wizard is the only page; afterwards it is gone. */
export const setupPage: CanActivateFn = () => {
  const session = inject(Session);
  return session.status()?.setupRequired ? true : inject(Router).parseUrl('/');
};

/** Pages for people who are not signed in: sign-in and registration. */
export const signedOut: CanActivateFn = () => {
  const session = inject(Session);
  const router = inject(Router);
  if (session.status()?.setupRequired) {
    return router.parseUrl('/setup');
  }
  return session.user() ? router.parseUrl('/') : true;
};

export const registrationOpen: CanActivateFn = () => {
  return inject(Session).status()?.registrationEnabled ? true : inject(Router).parseUrl('/login');
};

export const signedIn: CanActivateFn = () => {
  const session = inject(Session);
  const router = inject(Router);
  if (session.status()?.setupRequired) {
    return router.parseUrl('/setup');
  }
  return session.user() ? true : router.parseUrl('/login');
};

export const instanceAdmin: CanActivateFn = () => {
  return inject(Session).user()?.instanceAdmin ? true : inject(Router).parseUrl('/');
};
