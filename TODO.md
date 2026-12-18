# TODO

Open work only; finished items live in git history. Client-side product TODOs live in the Hufly app repo (`../Hufly/TODO.md`). Requirements: `../Hufly/REQUIREMENTS.md`. Data model: `docs/domain-model.html`.

## Open decisions
- [ ] Payment model (BIZ-6): the app is free for now (decided 2026-10-09); in-app purchases may come later. The subscription fields stay unused (TRIAL); then add prices to the website.

## Deferred features
- [ ] Email verification for self-signup (with email sending, USR-3); until then anyone can register any address and `EMAIL_IN_USE` tells whether an address has a login (10 registrations per IP and hour).
- [ ] LOW (security check 2026-10-04, series): `isOccurrence` scans an open-ended series up to the requested date (at most ~360 000 dates for DAILY up to year 3000), and every valid date of an open series can get its own `EventOccurrence`/`TaskOccurrence` row, so restamping grows with them. Bound the key to e.g. 10 years after the first date and cap rows per series if abuse shows up.
- [ ] General API rate limiting per user (only password logins, registrations, invite codes and picture uploads (4 per account and minute) are limited so far). Move limiter and version-counter state to a shared store (Redis) before running more than one server instance.
- [ ] MEDIUM (external edge probe 2026-11-08, `sensitive-path-probe.sh`): unauthenticated requests are not rate-limited at the edge. A burst of 250 GETs to `/.env` all returned 401, never 429 (schneaggchat.lerchenflo.eu returns 429 under the same burst). The JWT filter appears to 401 before any limiter counts the request, so an attacker can flood unauthenticated endpoints without a cap. Put a per-IP limiter ahead of the auth filter (or at the edge, nginx/Cloudflare) for unauthenticated paths. Ties into the "General API rate limiting per user" item above. No secret paths were exposed by the probe — all `.env`/keys/actuator/config returned 401/403/404; `/error` returns a bare `{"status":999,...}` with no stack trace.
- [ ] LOW: after the rollout of lesson deadlines and event reminder times (2026-12) `ServerMarks` with its `EVENT_TIMES` checks and `EventMigration` are no longer needed; remove them from February 2027 on, once every server ran with them for 15 days.
- [ ] Emailing generated passwords (USR-3).
- [ ] **Due end of January 2027.** FCM installation ids (decided 2026-12-09): Android apps may send a Firebase installation id (FID) as push `token`; the server sends it with `setToken`, which FCM accepts only "during the transition period" (no end date published yet; Instance ID shutdown "as early as September 29, 2027"). By end of January 2027: upgrade firebase-admin to >= 9.10.0 and send FIDs with `setFid` (tell them from old registration tokens, e.g. by length). Old app versions still on getToken stop getting pushes at the shutdown.
- [ ] LOW: an admin knows the generated password of a login the stable created until the member changes it; `mustChangePassword` is enforced only by the client. Once that login joins another stable, the admin could log in with it. Enforce the change on the server (e.g. only `POST /users/me/password` until changed) if that matters.
