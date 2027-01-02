// How often an open artifact page asks for news. Every check is a Worker request, and the account
// shares 100,000 a day across all products, so a page nobody is using checks less often. Anything
// happening (a click, a key, coming back to the tab, a new event) makes it quick again.
export const POLL_MS = { active: 5_000, quiet: 15_000, idle: 60_000 } as const;

/** The wait before the next check, `since` ms after something last happened on the page. */
export function pollDelay(since: number): number {
  if (since < 2 * 60_000) return POLL_MS.active;
  if (since < 10 * 60_000) return POLL_MS.quiet;
  return POLL_MS.idle;
}
