# Version plans

One file per planned minor, written before its first package starts
(ADR-0029). A plan is a proposal until the operator has answered its
questions; the answers are then recorded in the plan and in
`docs/PROJECT_PLAN.md`.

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
