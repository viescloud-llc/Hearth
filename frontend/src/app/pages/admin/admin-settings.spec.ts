import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { provideApiConfiguration } from '../../api/api-configuration';
import { AdminSettings } from './admin-settings';

describe('AdminSettings', () => {
  async function show(settings: object) {
    TestBed.configureTestingModule({
      imports: [AdminSettings],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    const fixture = TestBed.createComponent(AdminSettings);
    TestBed.inject(HttpTestingController).expectOne('/api/admin/settings').flush(settings);
    await new Promise((resolve) => setTimeout(resolve));
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  const BASE = { googleClientSecretSet: false, registrationEnabled: false };

  it('pre-fills the base URL from the address in use when none is saved', async () => {
    const page = await show({ ...BASE, baseUrl: null, detectedBaseUrl: 'https://hearth.example.org' });
    expect((page.querySelector('input[name=baseUrl]') as HTMLInputElement).value).toBe('https://hearth.example.org');
    expect(page.querySelector('.warning')?.textContent).toContain('No base URL is saved yet');
  });

  it('warns when the saved base URL is not the address in use', async () => {
    const page = await show({ ...BASE, baseUrl: 'https://hearth.example.org', detectedBaseUrl: 'http://10.0.0.5:8080' });
    expect(page.querySelector('.warning')?.textContent).toContain('http://10.0.0.5:8080');
  });

  it('says nothing when they match', async () => {
    const page = await show({ ...BASE, baseUrl: 'https://hearth.example.org', detectedBaseUrl: 'https://hearth.example.org' });
    expect(page.querySelector('.warning')).toBeNull();
  });
});
