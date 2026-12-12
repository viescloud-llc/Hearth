import { HttpErrorResponse } from '@angular/common/http';

import { problemMessage, problemOf } from './problem';

describe('problem', () => {
  const failure = (error: unknown, status = 409) => new HttpErrorResponse({ error, status });

  it('reads the server message from an object body', () => {
    expect(problemMessage(failure({ code: 'last-admin', detail: 'An instance needs at least one instance admin.' }))).toBe(
      'An instance needs at least one instance admin.',
    );
  });

  it('reads it from a text body too, as calls without content receive it', () => {
    const error = failure(JSON.stringify({ code: 'wrong-password', detail: 'The current password is not correct.' }), 400);
    expect(problemOf(error)).toEqual({ code: 'wrong-password', detail: 'The current password is not correct.' });
    expect(problemMessage(error)).toBe('The current password is not correct.');
  });

  it('falls back to general messages', () => {
    expect(problemMessage(failure('<html>Bad gateway</html>', 502))).toBe('Something went wrong. Please try again.');
    expect(problemMessage(failure(null, 0))).toBe('The server cannot be reached.');
    expect(problemMessage(new Error('boom'))).toBe('Something went wrong. Please try again.');
  });
});
