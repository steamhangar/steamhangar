# ADR-0029: Version numbering and release candidates

Status: Accepted, amended 2026-12-27 (version list and size, see the end)

Date: 2026-10-18

Related: `docs/PROJECT_PLAN.md` §11 item 13 (version blocks),
`docs/handover/post-0.1.0-roadmap.md` "Release plan", ADR-0016 (freeze),
WP VER-1, RELEASE-SPLIT-1 (rc22). Extended by ADR-0031 (component
versions under the one product version).

## Context

The original `v0.1.0` was Phases 0-5 (requirements A1-A14 without the
embedded tsnet profile), one tag and the announcement. That scope was
essentially reached with `v0.1.0-rc1` to `rc12` (2026-10-01 to
2026-10-04). From `rc13` on, almost every candidate carried new features
(update check, content packages, live graph, depot preview, the rc20 web
redesign) and the database schema grew from about v17 to v33, all under
the `0.1.0-rc` label. A release candidate stopped meaning "the thing we
intend to ship, under test" and became "the next feature build". Nothing
in the working agreement said what an rc may contain, so every new idea
went into the next rc instead of the next version.

## Decision (user, 2026-10-18)

1. **Path to `v0.1.0` final is unchanged** (Weg C): rc21 keeps its
   feature scope (Android parity and cache health), rc22 is release
   hardening including RELEASE-SPLIT-1, then `v0.1.0` final. No scope
   freeze is imposed on rc21/rc22; the rules below apply from 0.2.0 on.

2. **Minor (`0.X.0`) = one themed feature set.** Each minor has a goal,
   an entry and exit criterion and a package list (typically 5-10
   packages) written into the roadmap before its first package starts.
   An idea that comes up while a minor is in progress goes into a later
   minor unless the user explicitly pulls it in. Schema bumps and
   breaking changes (config, API, volume layout) only happen in a minor,
   and each one names its migration in the minor's exit criterion.

3. **Release candidate (`0.X.0-rcN`) = feature freeze.** From `rc1` of a
   minor on, only fixes for that minor's scope land; no new packages.
   If a minor reaches `rc4` without being ready, the orchestrator stops
   and puts the scope back to the user (cut, move or continue) before an
   `rc5`.

4. **Work inside a minor (user, 2026-10-18, Weg A).** The package cut
   happens once, in the minor's first session, not ahead for all
   minors. It groups the packages into 2-3 milestones. Every package
   still runs coder, reviewer, branch CI and merge to `main` on its own.
   After each milestone the dev instance is rebuilt and the user checks
   it (browser, APK); production gets no tag before `rc1`. A production
   tag in between needs the user's yes and only serves a package that
   needs a production measurement. Reason: the release chain per tag
   (full CI incl. Android and goldens, deploy Antrag, rollout check, the
   usual `.1`/`.2` follow-up) was the largest cost of the 0.1.0 series
   (21 tags in 18 days); one chain per minor saves the session limit.

5. **Patch (`0.X.Y`) = fixes only** on a released minor: no features, no
   schema bump unless the fix itself needs one.

6. **Major (`1.0.0`, accepted 2026-10-18):** `1.0.0` is tagged when
   (a) the product is publicly announced under its final name, (b) the
   operator-facing contract is declared stable and documented (`/v1` API,
   compose file and env keys, volume layout, agent and app pairing),
   (c) every upgrade from the previous minor has a tested migration, and
   (d) at least one minor ran in production without a breaking change.
   After `1.0.0` a breaking change of that contract raises the major
   (`2.0.0`), features raise the minor, fixes the patch (SemVer). Until
   then, in `0.x`, a minor may break the contract as long as it ships a
   migration.

## Versions after 0.1.0 (user, 2026-10-18)

The former v0.2.0 block (GameHangar, privacy, schedules, agents) and
the later blocks are re-cut into small minors:

- 0.2.0 rename to GameHangar (D18 incl. logo) and LAUNCHER-PREP-1
  (launcher-neutral game identity in API, schema and apps)
- 0.3.0 privacy mode (D22) and the store night fill (LIBRARY-META-1d)
- 0.4.0 agents and devices (Weg B for agents with the installer, D28,
  D29, D5)
- 0.5.0 Steam accounts (D2, D3)
- 0.6.0 schedules (D8), then the public announcement (WP 5.6)
- 0.7.0 and later: beyond Steam and integrations

A database change alone is not a breaking change: the schema is
internal and migrates on start. What breaks is the operator- and
client-facing contract. The one known contract risk ahead is the game
identity (today the numeric Steam app id in `/v1` and both apps), which
other launchers do not share. LAUNCHER-PREP-1 settles it before `1.0.0`,
riding on the 0.2.0 rename where the Android app has to be reinstalled
anyway, so D17 multi-launcher can ship as a 1.x minor instead of
`2.0.0`.

The announcement comes once schedules are in (0.6.0), so every public
user starts on the final name with privacy mode, the real agent
install, Steam accounts and schedules in place.

## Consequences

- The `0.1.0-rc` series ends at rc22 (plus rc22.x fixes); its tag
  history stays as it is.
- Every minor's planning session writes its package list into both
  roadmap places before delegating; additions during the minor need the
  user's yes and are recorded there.
- Status reports name the minor and, during an rc, state that only
  fixes landed.

## Amendment 2026-12-27: version list and size (VER-LIST-1)

Decided by the operator in the question session (Q40-1, Q50-1, Q60-5 and
Q20-5; `docs/handover/qa-session-2026-12-26.md`). The text above stays as it
was decided on 2026-10-18; where it differs, this amendment holds.

The section "Versions after 0.1.0" is replaced by this order. Themes that were
two in one minor are now two minors:

- 0.2.0 rename to GameHangar and launcher-neutral identity (LAUNCHER-PREP-1 in
  full: API, schema, web and app)
- 0.3.0 privacy mode, with the store night fill in its highest level
- 0.4.0 devices: own keys, pairing, installer, signed self-update of the agent
- 0.5.0 storage: size limit, cleanup suggestions, device history
- 0.6.0 Steam login by QR code
- 0.7.0 several Steam accounts
- 0.8.0 schedules, failure test, then the public announcement (before: 0.6.0)
- 0.9.0 written contract and upgrade tests, only fixes besides
- 1.0.0 after 0.9.0 ran in production for four weeks, by the criteria of point 6
- other launchers and integrations (before: 0.7.0 and later) come after 1.0.0

Also changed:

- **Point 1:** the `0.1.0-rc` series ends with rc25 (plus fixes), not rc22; rc25
  becomes `v0.1.0`.
- **Point 2, size:** "typically 5-10 packages" is not met by 0.2.0 (25), 0.3.0
  (14), 0.4.0 (21), 0.6.0 (12) and 0.8.0 (30). The operator chose the full
  scope; the size follows from it. The plan of each names what can move out if
  the version gets too long. The rule stays the aim for later minors.
- **Point 2, theme:** 0.2.0 and 0.8.0 each hold more than one theme on purpose.
- **Point 4:** after a milestone the dev instance is rebuilt as before, but an
  unattended run goes on and waits for the operator's look only before `rc1`.
  This was never asked: it is a reading of the orchestrator, and an objection
  is enough to go back to the look after each milestone.
- **Tags (Q-R1):** release-candidate tags may be set by the run; final tags need the operator's yes
  (`docs/planning/unattended-run.md`).
