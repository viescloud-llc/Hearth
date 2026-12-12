import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { provideApiConfiguration } from '../api/api-configuration';
import { Activity } from './activity';

describe('Activity', () => {
  async function show(entries: object[]) {
    TestBed.configureTestingModule({
      imports: [Activity],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideApiConfiguration('')],
    });
    const fixture = TestBed.createComponent(Activity);
    TestBed.inject(HttpTestingController).expectOne('/api/audit').flush(entries);
    await new Promise((resolve) => setTimeout(resolve));
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('says who did what, where, and whether it was on a kiosk', async () => {
    const page = await show([
      { id: 'a1', at: '2026-12-11T18:00:00Z', action: 'UPDATED', calendarName: 'Olivia', summary: 'Dentist', actorName: 'Max', onKiosk: true },
      { id: 'a2', at: '2026-12-11T17:00:00Z', action: 'DELETED_ALL', calendarName: 'Olivia', summary: 'Swimming', actorName: 'Noah', onKiosk: false },
      { id: 'a3', at: '2026-12-11T16:00:00Z', action: 'CREATED', calendarName: 'Family', actorName: 'Kid', onKiosk: true },
    ]);
    const rows = Array.from(page.querySelectorAll('.row span:first-child')).map((row) => row.textContent?.replace(/\s+/g, ' ').trim());
    expect(rows[0]).toBe('Max changed Dentist in Olivia · on a kiosk screen');
    expect(rows[1]).toBe('Noah deleted every occurrence of Swimming in Olivia');
    expect(rows[2]).toBe('Kid added (No title) in Family · on a kiosk screen');
  });

  it('says so when there is nothing', async () => {
    expect((await show([])).textContent).toContain('Nothing yet.');
  });
});
