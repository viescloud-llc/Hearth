import { provideHttpClient } from '@angular/common/http';
import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';

import { provideApiConfiguration } from './api/api-configuration';
import { routes } from './app.routes';
import { Session } from './core/session';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding()),
    // Sends the CSRF token from the XSRF-TOKEN cookie back in a header on every change.
    provideHttpClient(),
    // The API is served from the same origin as the frontend; generated paths already start with /api.
    provideApiConfiguration(''),
    provideAppInitializer(() => inject(Session).load()),
  ],
};
