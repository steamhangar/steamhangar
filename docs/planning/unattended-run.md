# Rules for an unattended run (PLAN-RULES)

Status: accepted by the operator on 2026-12-27 (Q-R1 Weg A, Q-R2 Weg A, Q-R3
Weg A with one amendment, section 5). Three points were not asked and are
readings of the orchestrator, marked where they stand: package lists (section 2),
lead over production and milestones (section 3); an objection is enough.
The answers to all other questions are in
`docs/handover/qa-session-2026-12-26.md` and in the version plans.

## 1. Goal

After the question session the orchestrator builds one version after the other
without asking again, and stops by itself where a decision, a device or
production is needed.

## 2. What already holds

- Pushes to `wp/*`, `main` and `v*` tags are allowed once tests,
  `verify` and CI are green (operator, 2026-10-02).
- A green branch is merged into `main` without asking (2026-10-01).
- Review findings that need no decision are fixed without asking.
- The run sets `-rcN` and `-rcN.M` tags itself when everything in section 3 is
  green and no open question blocks that tag. Final tags (`vX.Y.0`) always need
  the operator's yes (Q-R1, 2026-12-27).
- Every api, core or dns behaviour change needs an ADR-0016 exception until
  `v0.1.0` final. After it the freeze is over, so of the versions ahead only
  rc25 needs one. It is accepted (Q-R3, 2026-12-27) and covers its text only.
- One minor is one theme; no new packages after its `rc1`; stop before `rc5`
  (ADR-0029). The order is 0.2.0 rename, 0.3.0 privacy, 0.4.0 devices, 0.5.0
  storage, 0.6.0 QR login, 0.7.0 several accounts, 0.8.0 schedules, failure test
  and announcement, 0.9.0 contract and upgrade tests, 1.0.0.
- `CLAUDE.md` asks to show the package list of a phase before delegating. The run
  names it in its report at the start of a version and goes on without waiting,
  because the lists are in the accepted plans. (Reading of the orchestrator, not
  an answer; an objection is enough.)

## 3. What the run does on its own

For each version, in order:

1. Read the plan and check it against `main`: counts, line numbers, the next free
   schema and ADR number. Only a question that is really new is recorded.
2. Coder, review, fix, branch CI, merge to `main`, package by package. At most
   five agents at a time.
3. Goldens round: every changed picture is looked at, not only counted.
4. Release notes, `verify full`, green CI on `main`, component versions.
5. Set the rc tag, check the publish run and the image digests.
6. File the rollout request. Production is never changed by the run.
7. Start the next version, within the lead below.

**Lead over production (Q-R2).** The next version may be built while the last
one waits for its rollout, but it gets no tag before that rollout is confirmed,
and the version after it does not start. So at most one tagged version is ahead of
production. A fault found in production goes first. (The answer is "one version
ahead"; that the tag waits is a reading of the orchestrator.)

**Before v0.2.0.** The way there is fixed: rc25 is tagged and rolled out, the four
checks of Q20-2 pass, the operator says yes to `v0.1.0`.

**v0.2.0 is built ahead (operator, 2026-12-28).** Its packages are built and
reviewed now on the integration branch `wp/v0.2.0`. Nothing of it reaches `main`
before the `v0.1.0` tag, and a fault in rc25 goes first. Packages that need the
released `v0.1.0` (MIG-1) or the organisation rename (T3) still wait.

**Branches.** The next minor starts on `main` once the previous `rc1` is
published. A fix for that rc is made on a `wp/` branch from its tag, tagged
from there, and merged forward into `main`. Only v0.2.0 waits for a final tag
(`v0.1.0`); no later minor does.

**Work notes.** ANN-5a to c of the v0.8.0 plan are preferably built right after
`v0.2.0-rc1`, once the operator created the private repository.

**Milestones.** ADR-0029 lets the operator look at the dev instance after each
milestone. The run rebuilds it, says what to look at and goes on; it waits for
the look only before `rc1`. (Reading of the orchestrator, never asked; an
objection is enough.)

**Rehearsals.** The run cannot start the publish workflow by hand. A plan that
needs a publish rehearsal lists it as an operator task. v0.2.0 and v0.4.0 do.

**Waiting for the operator.** A package that needs an operator task (section 8 of
each plan) waits alone; the run goes on with all that do not depend on it.

A question that turns up on the way is handled by its kind:

| Kind | What the run does |
|---|---|
| Small and reversible (wording, layout, internal structure) | takes the recommendation, lists it in the report |
| Changes what the operator or a client sees as contract, storage, security or privacy | stops this package, records an open decision, goes on with packages that do not depend on it |
| Outside the accepted freeze exception (rc25) | as above; the exception is never stretched |

## 4. When the run stops

The whole run stops, with a report, when:

- `main` is red and one fix attempt with a review did not make it green;
- a package fails its review three times;
- a published release turns out to be broken (the next rc holds only the fix);
- production reports data loss, a failed migration or an outage;
- a version would need `rc5`;
- nothing is left that does not depend on an open decision, an operator task or
  a rollout.

It does not stop for a flaky check that is known by name in the roadmap: that
one is run again by the next push and noted.

## 5. Operator questions, answered 2026-12-27

**Q-R1 Tags. May the run set release-candidate tags itself?**
- Weg A (recommended): yes for every `-rcN` and `-rcN.M`, when everything in
  section 3 is green and no open question blocks that tag. Final tags
  (`vX.Y.0`) always wait for the operator.
- Weg B: ask before every tag.
- Default if open: Weg B. The run builds up to the tag and waits there.
- **Answer: Weg A.**

**Q-R2 Order. May the next version start before the last one is rolled out?**
- Weg A (recommended): building yes, but at most one version ahead of
  production. A fault found in production goes first.
- Weg B: no limit. Faster, but a fault found late can touch several versions.
- Weg C: wait for each rollout. Safest and slowest.
- Default if open: Weg A.
- **Answer: Weg A.** How it is read: "Lead over production" in section 3.

**Q-R3 Freeze exception for rc25. Is the exact text in ADR-0032 accepted?**
- Weg A (recommended): yes, as written. Anything beyond the text is asked
  again.
- Weg B: no. rc25 is dropped or changed; v0.1.0 final then comes from rc24.1.
- Default if open: no. rc25 stays on its branch.
- **Answer: Weg A, amended the same day** by FINISH-SWITCH-1 Weg B: the exception
  also covers exactly one setting "Finish interrupted downloads", on by default, in
  `config.py` and `settings_store.py`, with a switch in the web and app settings.
  ADR-0032 gets this text before rc25 is merged. Anything beyond it is asked
  again.

Settled without a question: the run reports once per tag, per stop and per new
open decision, not daily.

## 6. What always stays with the operator

- Rollouts and every change to production, its settings and its rate limit.
- Final tags and the public announcement.
- Accounts, names, purchases, repository and organisation settings, secrets and
  signing keys.
- Deleting remote branches, tags or releases.
- Checks on real devices and PCs.
- Resetting the test instance and switching on its scheduler or its garbage
  collection.
