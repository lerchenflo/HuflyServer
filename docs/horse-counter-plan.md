# Horse counter on the website - Plan
Status: in progress · Date: 2026-12-10

## Goal
The sales homepage shows how much Hufly is used: one sentence with live numbers (members, stables, horses) that count up from 0 when the page opens, like the counters on schneaggchat.lerchenflo.eu/stats.html.

## Scope / non-goals
- In: a public, login-free endpoint with three totals; a band on `index.html` between the hero and "Funktionen" with a count-up animation.
- Not: a separate stats page, refreshing while the page is open, numbers per stable, history or charts, the app itself.

## Decisions
| # | Question | Decision | Why | Date |
|---|---|---|---|---|
| 1 | Where | Homepage band on `index.html` | user | 2026-12-09 |
| 2 | Numbers | Horses, stables, members | user | 2026-12-09 |
| 3 | Live | Fetch once on page open, count up | user | 2026-12-09 |
| 4 | Delivery | Public JSON `GET /public/stats`, numbers cached in memory for 5 min | the resource cache in `WebsiteConfig` keeps transformed HTML forever; the cache keeps bots from loading the DB | 2026-12-09 |
| 5 | Members | Live memberships (someone in 2 stables counts twice) | user, simpler query | 2026-12-09 |
| 6 | Test data | Count everything, no exceptions | user | 2026-12-09 |
| 7 | Small numbers | Always show the band | user | 2026-12-09 |
| 8 | Style + wording | Stripe-style row ("The backbone of global commerce"): big headline "Hufly – die App für deinen Stall", below 3 large numbers with short captions "Mitglieder nutzen Hufly" · "Ställe" · "Pferde verwaltet", hairline dividers; layout pattern only, Hufly colours and fonts. Singular captions for 1 ("Mitglied nutzt Hufly", "Stall", "Pferd verwaltet") | user picked the Stripe reference after web research (stripe.com, github.com) | 2026-12-10 |
| 9 | Number format | Exact live numbers, no rounding ("120+") | user; rounding only looks right with large numbers | 2026-12-10 |

## Reuse
- Existing code used:
  - `StableRepository.findByDeletedFalse()` (`repository/StableRepository.kt:14`) for the stable count, as stables are few.
  - `Clock` (`core/Time.kt:19`) for the cache age.
  - The website's colour tokens and dark mode (`static/assets/site.css`, `assets/theme.js`); no new colours.
  - The count-up idea from SchneaggchatV3server's `static/js/stats.js` (`animateNumber`), rewritten with `requestAnimationFrame` and an ease-out curve instead of 50 fixed steps.
- Duplicates merged: none found.
- New reusable pieces: `website/PublicStatsService` (cached totals); further public numbers would be added there.

## Design
- Repositories: `HorseRepository.countByDeletedFalse(): Long`, `UserRepository.countByDeletedFalse(): Long` (memberships, erased ones have `deleted = true`). The fakes get the same.
- `website/PublicStatsService.stats(): PublicStats(horses, stables, members)`: recomputes when the cached value is older than 5 minutes, otherwise answers the cached one. `@Volatile` snapshot; with two requests at once, both may recompute (harmless).
- `website/PublicStatsController`: `GET /public/stats` -> `{"horses": n, "stables": n, "members": n}`. No auth, no parameters, no request body.
- `SecurityConfig`: `.requestMatchers(HttpMethod.GET, "/public/stats").permitAll()`.
- Website:
  - `index.html`: new `<section class="usage" hidden>` after the hero: headline `<h2>`, then a row of three cells, each a large `<strong data-stat="members|stables|horses">` number over a caption `<span data-caption>`, separated by hairlines (`--outline-variant`); on phones the row stacks.
  - New `assets/stats.js` (deferred): `fetch('/public/stats')`. On success it fills the elements, shows the band and counts up over about 1.2 s with an ease-out curve; numbers are formatted with `toLocaleString('de-AT')` and the captions switch to their singular for 1. With `prefers-reduced-motion` it shows the final numbers at once. On failure the band stays hidden.
  - `site.css`: band styles from the existing tokens, also for phones and dark mode.

## Compatibility + migration
- No data migration: counts read existing fields.
- No app-facing change; app versions are unaffected.

## Security + privacy
- Public by function: the endpoint answers only three totals over all stables, nothing per stable or per person. No caller identity is involved.
- Abuse: at most one count round per 5 minutes, whatever the request rate.
- Business numbers become public (decision 7: always shown).
- Run `spring-endpoint-security-check` on the endpoint after step 3.

## Steps
1. [x] Horse and stable totals (TDD): `HorseRepository`, `FakeHorseRepository`, new `website/PublicStatsService.kt` and its test. Check: `./gradlew test`. Risk: low. Rollback: revert the commit.
2. [x] Member total plus the 5-minute cache (TDD): `UserRepository`, `FakeUserRepository`, `PublicStatsService` and its test (cache tested with a fake `Clock`). Check: tests. Risk: low.
3. [x] Endpoint (TDD): new `PublicStatsController`, `SecurityConfig`, MockMvc test (200 without a login, JSON fields, POST refused), CLAUDE.md layout row. Check: tests, then the security check. Risk: a public route; rule A/B review.
4. Website: `index.html`, new `assets/stats.js`, `site.css`. Check: headless Chrome at desktop and phone width, light and dark, with the API stubbed; reduced-motion path; failure path hides the band. Risk: layout on phones.

## Done criteria + verification
- `./gradlew test` passes; the security check finds nothing new.
- Headless screenshots: the band reads correctly at 1100 px and 500 px, in light and dark.
- On the running server (after deploy): the homepage shows the real numbers and counts up.

## Open points
(empty)
