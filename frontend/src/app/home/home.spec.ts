import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { provideApiConfiguration } from '../api/api-configuration';
import { Home } from './home';

describe('Home', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [Home],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it('shows the server version once the status call answers', async () => {
    const fixture = TestBed.createComponent(Home);
    http.expectOne('/api/status').flush({ name: 'Hearth', version: '1.2.3' });
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Connected to Hearth 1.2.3');
  });

  it('says so when the server cannot be reached', async () => {
    const fixture = TestBed.createComponent(Home);
    http.expectOne('/api/status').error(new ProgressEvent('error'));
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('cannot be reached');
  });
});
