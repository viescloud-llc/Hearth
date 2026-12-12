import { Pipe, PipeTransform } from '@angular/core';

const STYLES = {
  /** 09:30 or 9:30 AM, as the browser's locale has it. */
  time: { timeStyle: 'short' },
  /** Mon */
  weekday: { weekday: 'short' },
  /** 14 */
  day: { day: 'numeric' },
  /** Monday 14 December */
  longDay: { weekday: 'long', day: 'numeric', month: 'long' },
  /** Monday, 14 December 2026 */
  full: { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' },
  /** 14 Dec 2026, 09:30 */
  dateTime: { dateStyle: 'medium', timeStyle: 'short' },
} satisfies Record<string, Intl.DateTimeFormatOptions>;

export type WhenStyle = keyof typeof STYLES;

const formatters = new Map<WhenStyle, Intl.DateTimeFormat>();

/** Formats a moment the way the viewer's own browser does: their language, their 12- or 24-hour clock. */
export function formatWhen(value: Date | string | number, style: WhenStyle): string {
  let formatter = formatters.get(style);
  if (!formatter) {
    formatter = new Intl.DateTimeFormat(undefined, STYLES[style]);
    formatters.set(style, formatter);
  }
  return formatter.format(value instanceof Date ? value : new Date(value));
}

@Pipe({ name: 'when' })
export class WhenPipe implements PipeTransform {
  transform(value: Date | string | number | null | undefined, style: WhenStyle): string {
    return value == null ? '' : formatWhen(value, style);
  }
}
