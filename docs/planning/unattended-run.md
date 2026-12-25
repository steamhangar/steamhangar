# Rules for an unattended run (PLAN-RULES)

Status: proposal. Nothing here is a permission until the operator has answered
the questions in section 5; the answers are then recorded here with their date.

## 1. Goal

After one question session the orchestrator builds one version after the other
without asking again, and stops by itself where a decision, a device or
production is needed.

## 2. What already holds

- Pushes to `wp/*`, `main` and `v*` tags are allowed once tests,
  `verify` and CI are green (operator, 2026-10-02).
- A green branch is merged into `main` without asking (2026-10-01).
- Review findings that need no decision are fixed without asking.
- A tag needs the operator's yes, except where a run was given it in advance.
- Every api, core or dns behaviour change needs an ADR-0016 exception until
  `v0.1.0` final. After it the freeze is over, so of the versions ahead only
  rc25 needs one.
- One minor is one theme; no new packages after its `rc1`; stop before `rc5`
  (ADR-0029).

## 3. What the run does on its own

For each version, in order:

1. Record the answers in the plan and in `docs/PROJECT_PLAN.md`.
2. Coder, review, fix, branch CI, merge to `main`, package by package. At most
   five agents at a time.
3. Goldens round: every changed picture is looked at, not only counted.
4. Release notes, `verify full`, green CI on `main`, component versions.
5. Tag (if Q-R1 allows it), check the publish run and the image digests.
6. File the rollout request. Production is never changed by the run.
7. Start the next version, if Q-R2 allows it.

**Branches.** The next minor starts on `main` once the previous `rc1` is
published. A fix for that rc is made on a `wp/` branch from its tag, tagged
from there, and merged forward into `main`. Only v0.2.0 waits for a final tag
(`v0.1.0`); no later minor does.

**Milestones.** ADR-0029 lets the operator look at the dev instance after each
milestone. The run rebuilds it, says what to look at and goes on; it waits for
the look only before `rc1`.

**Rehearsals.** The run cannot start the publish workflow by hand. A plan that
needs a publish rehearsal lists it as an operator task.

A question that turns up on the way is handled by its kind:

| Kind | What the run does |
|---|---|
| Small and reversible (wording, layout, internal structure) | takes the recommendation, lists it in the report |
| Changes what the operator or a client sees as contract, storage, security or privacy | stops this package, records an open decision, goes on with packages that do not depend on it |
| Outside the accepted freeze exception | as above; the exception is never stretched |

## 4. When the run stops

The whole run stops, with a report, when:

- `main` is red and one fix attempt with a review did not make it green;
- a package fails its review three times;
- a published release turns out to be broken (the next rc holds only the fix);
- production reports data loss, a failed migration or an outage;
- a version would need `rc5`;
- nothing is left that does not depend on an open decision.

It does not stop for a flaky check that is known by name in the roadmap: that
one is run again by the next push and noted.

## 5. Operator questions

**Q-R1 Tags. May the run set release-candidate tags itself?**
- Weg A (recommended): yes for every `-rcN` and `-rcN.M`, when everything in
  section 3 is green and no open question blocks that tag. Final tags
  (`vX.Y.0`) always wait for the operator.
- Weg B: ask before every tag.
- Default if open: Weg B. The run builds up to the tag and waits there.

**Q-R2 Order. May the next version start before the last one is rolled out?**
- Weg A (recommended): building yes, but at most one version ahead of
  production. A fault found in production goes first.
- Weg B: no limit. Faster, but a fault found late can touch several versions.
- Weg C: wait for each rollout. Safest and slowest.
- Default if open: Weg A.

**Q-R3 Freeze exception for rc25. Is the exact text in ADR-0032 accepted?**
- Weg A (recommended): yes, as written. Anything beyond the text is asked
  again.
- Weg B: no. rc25 is dropped or changed; v0.1.0 final then comes from rc24.1.
- Default if open: no. rc25 stays on its branch.

Settled without a question: the run reports once per tag, per stop and per new
open decision, not daily.

## 6. What always stays with the operator

- Rollouts and every change to production, its settings and its rate limit.
- Final tags and the public announcement.
- Accounts, names, purchases, repository and organisation settings, secrets.
- Deleting remote branches, tags or releases.
- Checks on real devices and PCs.
- Resetting the test instance and switching on its scheduler or its garbage
  collection.
