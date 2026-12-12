import { HttpErrorResponse } from '@angular/common/http';

/** The parts of the server's problem response the application uses. */
export interface Problem {
  /** A stable identifier of the kind of failure, such as "event-changed". */
  code?: string;
  /** The message for the person. */
  detail?: string;
}

/**
 * The problem the server described for a failed call. Calls that expect no content ask for the
 * response as text, so the body may arrive as JSON text rather than as an object.
 */
export function problemOf(error: unknown): Problem {
  if (!(error instanceof HttpErrorResponse)) {
    return {};
  }
  let body: unknown = error.error;
  if (typeof body === 'string') {
    try {
      body = JSON.parse(body);
    } catch {
      return {};
    }
  }
  if (body && typeof body === 'object') {
    const { code, detail } = body as { code?: unknown; detail?: unknown };
    return { code: typeof code === 'string' ? code : undefined, detail: typeof detail === 'string' ? detail : undefined };
  }
  return {};
}

/** A failure whose message is already written for the person, such as declining to say who they are. */
export class UserFacingError extends Error {}

/** The message the server sent for a failed call, or a general one when it sent none. */
export function problemMessage(error: unknown): string {
  if (error instanceof UserFacingError) {
    return error.message;
  }
  if (error instanceof HttpErrorResponse && error.status === 0) {
    return 'The server cannot be reached.';
  }
  return problemOf(error).detail || 'Something went wrong. Please try again.';
}
