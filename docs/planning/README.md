# Version plans

Written before the first package of a minor starts (ADR-0029). A plan is a
proposal until the operator has answered its questions; the answers are then
recorded in the plan and in `docs/PROJECT_PLAN.md`. All plans below are accepted
(2026-12-27).

## Which file holds which version

The version order was decided on 2026-12-27 (Q40-1, Q50-1, Q60-5). Three files hold
two or more versions, because their parts share one design; the file name says
which.

| Version | Theme | File | Packages | Size |
|---|---|---|---|---|
| 0.2.0 | rename to GameHangar, launcher-neutral identity | `v0.2.0.md` | 25 | 42.5 h |
| 0.3.0 | privacy | `v0.3.0.md` | 14 | 22 h |
| 0.4.0 | devices: own keys, installer, self-update | `v0.4.0-v0.5.0.md`, Part A | 21 | 36.5 h |
| 0.5.0 | storage: limit, cleanup, device history | `v0.4.0-v0.5.0.md`, Part B | 9 | 15.5 h |
| 0.6.0 | Steam login by QR code | `v0.6.0-v0.7.0.md`, Part A | 12 | 20.5 h |
| 0.7.0 | several Steam accounts | `v0.6.0-v0.7.0.md`, Part B | 10 | 18 h |
| 0.8.0 | schedules, failure test, announcement | `v0.8.0-v1.0.0.md` | 30 | 52 h |
| 0.9.0 | contract and upgrade tests | `v0.8.0-v1.0.0.md`, 3.8 | 5 | 9 h |
| 1.0.0 | retired names removed | `v0.8.0-v1.0.0.md`, 3.8 | 1 | 1 h |

Until 2026-12-27 the files were named after the older order: `v0.4.0.md` is now
`v0.4.0-v0.5.0.md`, `v0.5.0.md` is `v0.6.0-v0.7.0.md`, `v0.6.0.md` is
`v0.8.0-v1.0.0.md`. Older notes and commits use the old names. The rules for the
run are in `unattended-run.md`.

Sizes are the coder's work per package; review, CI and goldens come on top.

## Sections of a plan

Every plan has these sections, in this order:

1. **Goal and exit criteria**: two or three sentences, what the operator can
   do afterwards that they cannot do now.
2. **State today**: what exists in the code, with `file:line`, and which
   parts of the roadmap entry are out of date.
3. **Design**: the smallest design that reaches the goal, alternatives in one
   line each, one recommendation. New or changed API, schema, settings, agent
   and app versions named exactly.
4. **Packages**: a table with ID, content, files, size (at most ~2 hours
   each), dependencies, tests, and what can run in parallel; grouped into two
   or three milestones.
5. **Upgrade and rollback**: what the operator does, what cannot be undone.
6. **Risks and measurements**: what is assumed, how it is checked, what only
   the operator can measure.
7. **Operator questions**: only real decisions. Each with an ID, the question
   in plain words, options (Weg A / Weg B), what each one means for the
   operator, a recommendation, and the default an unattended run uses if the
   question stays open ("stop" is a valid default). Mark the questions that
   block the start.
8. **Operator tasks**: things only the operator can do (accounts, purchases,
   devices, production changes), with the moment they are needed.
