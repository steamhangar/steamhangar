# Question session 2026-12-26

All decisions that would stop an unattended run, collected on the night of
2026-12-25. Eight rounds of four questions. "Rec." is the recommendation,
"open" is what the run does if the question stays unanswered. The full text of
every option is in the plan named in the round's heading; the answers are
recorded there, here and in `docs/PROJECT_PLAN.md`.

**All 33 were answered on 2026-12-27** (section "Answers"). The rounds below are
kept as they were asked; the plan files got new names since
(`docs/planning/README.md`).

## Round 1: rc25, finish interrupted downloads (ADR-0032)

ADR-0032 is on the branch `wp/finish-interrupted-1-adr`, not on `main`.

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| Q-R3 | Is the exact text of the freeze exception accepted? | A yes, as written. B no, rc25 is changed or dropped | A | rc25 stays on its branch |
| FINISH-UNCACHED-1 | A PC did not finish updating a game that is installed but not in the cache. Load it? | A leave it. B load the whole game, possibly 100 GB for a small patch | A | A |
| FINISH-PAUSED-1 | A download was paused by hand, then the PC was shut down. Finish it? | A yes, too. B no; only if the measurement shows that Steam tells the cases apart | A | A |
| FINISH-SWITCH-1 | How is the feature switched off? | A together with the cache-miss trigger, which also ends automatic updates by day. B an own switch, one more package | A | A |

One more, found while building FINISH-API-1d; it is asked on its own after
round 1:

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| FINISH-MIXED-1 | Two PCs left the same game unfinished: one as a new game, the other as an update. Which rules apply? | A the update rules as soon as one PC lists it as an unfinished update, so it only starts when it is already cached. B the rules of the PC that is offline, so a full download is possible | A | the game waits, nothing is loaded |

What counts as a difference: every PC with an unfinished entry, online PCs and
the old id of a renamed PC (up to 7 days) included. A PC that has the game
completely installed does not count; then the new-game rules apply.

## Round 2: start and rules of the run (v0.2.0.md, unattended-run.md)

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| Q20-1 | Which state becomes `v0.1.0` final? | A rc25, once it runs in production. B rc24.1, sooner and without the new feature | A | no final tag, v0.2.0 does not start |
| Q20-2 | Which checks hold the final tag back? | A four: a prefill succeeds in production, three days without a new fault, the agent installs for a normal Windows user, the database is in the backup job. B every open box | A | no final tag |
| Q-R1 | May the run set rc tags itself? | A yes, when everything is green and no open question blocks the tag; final tags always wait. B ask each time | A | B |
| Q-R2 | May the next version start before the last one is rolled out? | A build at most one version ahead of production. B no limit. C wait for each rollout | A | A |

## Round 3: order of versions and the rename (all plans, v0.2.0.md)

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| Q40-1, Q50-1, Q60-5 | Is this the order? 0.2.0 rename, 0.3.0 privacy, 0.4.0 devices, 0.5.0 storage, 0.6.0 QR login, 0.7.0 several accounts, 0.8.0 schedules, fault test and announcement, 0.9.0 contract and upgrade tests, 1.0.0 | A yes. B fewer, larger versions as before (six minors, up to 28 packages each). C another order | A | built in this order, no tag from 0.5.0 on |
| Q20-3 | What happens on GitHub? | A rename the organisation to `gamehangarhq`, repo to `gamehangar`, keep the old name as a placeholder. B new organisation and move the repo. C rename only the repo. D ask GitHub for the unused name `GameHangar` | A | the rest is built, no rc1 |
| Q20-4 | Permanent id of the new Android app? It can never be changed | A `dev.gamehangar.app`. B `io.github.gamehangarhq.app` | A | stop before the app package, no rc1 |
| Q20-5 | How far does the preparation for other launchers go now? | A API, database and both apps, as decided 2026-10-18. B only the API contract. C later, before 1.0.0 | B | A |

## Round 4: privacy (v0.3.0.md)

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| Q30-1 | What does a new install do before a level is chosen? | A sends nothing optional and asks. B starts in Standard | A | A |
| Q30-2 | How long is it remembered which device loaded which game on which day? | A for ever, with a setting in the storage minor. B at most 30 days in Private, now; older days are deleted for good | A | A |
| Q30-3 | Where do description and rating come from? | A the request to Valve that is made today anyway. B one or two store requests per game at night, only in Full details | A | A |
| Q30-4 | What happens to webhooks in Private? | A they keep running and are shown. B without device names and addresses. C off | A | A |

## Round 5: PC agent (v0.4.0-v0.5.0.md)

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| Q40-2 | How does the agent run on Windows? | A for the logged-on user, no administrator. B as a service with administrator, two more packages | A | A |
| Q40-3 | Is the installer signed? | A not yet, apply to the free programme before the announcement. B buy a certificate, about 150 to 300 dollars a year | A | A |
| Q40-4 | Does the agent update itself? | A no, one pasted command per PC. B yes, signed, two to three more packages | A | A |
| Q40-5 | Which systems? | A Windows, Linux desktop, Steam Deck. B also macOS, needs a Mac with Steam | A | A |

## Round 6: devices, storage, public notes (v0.4.0-v0.5.0.md, v0.8.0-v1.0.0.md)

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| Q40-6 | What may other people's phones do? | A everything, but each can be removed on its own. B also a restricted "look and load" phone, two more packages | A | A |
| Q40-7 | What does a PC's name hang on? The wish was the MAC address | A the agent's own id. B the MAC address | A | A |
| Q40-8 | Over the storage limit, may other new games be stored while SteamHangar itself loads something? The decision of 2026-10-18 says no | A yes, simple and complete. B no, strict, one more package, new parts may be missing until the next run | A | this package and the rc1 wait |
| Q60-6 | A first name, a server name and home-network details stand in public work notes | A replace them in the current files; the history keeps them. B also move the notes to a private repository, about three packages. C leave them | A | A |

## Round 7: Steam accounts (v0.6.0-v0.7.0.md)

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| Q50-0 | May a program of our own handle the Steam login token? Without HTTPS somebody who controls the home network could swap the QR code | A yes, with a warning and the terminal first on pages without HTTPS. B no, the QR login is dropped. C yes, but no code at all without HTTPS | A | stop before that package |
| Q50-2 | Shall other people's Steam accounts be on the server at all? | A yes, if they agree themselves after a notice. B no, several accounts are dropped. C only a second account of the operator | A | built on a branch, no merge, no tag |
| Q50-3 | How is shown whose game it is? | A account names on the opened card and as a filter. B only "owned by 2 of 3". C a badge on every tile | A | A |
| Q50-4 | Valve's rules forbid automation; read literally that covers today's prefill. Say so in README and announcement? | A yes, two sentences. B no | A | text prepared, not merged |

## Round 8: schedules and announcement (v0.8.0-v1.0.0.md)

| ID | Question | Options | Rec. | Open |
|---|---|---|---|---|
| Q60-1 | What can a time window say about speed? | A full or limited, one limit. B an own number per window, one more package | A | A |
| Q60-2 | What happens to waiting automatic downloads when the window ends? | A they go on by day, as today. B the running game finishes, the others wait for the next window | B | B |
| Q60-3 | Quiet hours without any download, not even by hand? | A no. B yes, two more packages | A | A |
| Q60-4 | Is the failure test done before the announcement? | A yes. B later, about 16 hours less before it | A | A |

## Settled without a question

Each plan lists in its section 7 what it settled and which of these items
differ from an earlier decision. The ones worth a look (refreshed 2026-12-27
after the answers):

- v0.2.0: the compose project keeps its name, so no volumes are copied; no
  launcher measurements first; the run draws three logos and builds in the
  first, the operator picks later. The app package waits for the rename on
  GitHub, because the app id contains the name.
- v0.3.0: three levels instead of four; Private cannot be opened by a single
  env value. The night requests to the store follow the level Full details, no
  single value can start them; between 01:00 and 06:00, about half of the limit
  the community assumes.
- v0.4.0: only the main key can add devices; no tray icon. The self-update is on
  by default, can be switched off per PC, never installs an older version and only
  asks the own server; two key pairs, one of them a reserve kept offline that
  outranks the first if that one is stolen.
- v0.5.0: if vault-api stops, vault-core stores new games again after 5 minutes,
  even above the limit. The other way round a forgotten mark would switch the cache
  off for new games.
- v0.6.0: the terminal command still shows a QR code as text, also without HTTPS
  (reading of Q50-0 C: "no code" means the page and the app). No code through
  `localhost` either; the server believes HTTPS only
  from a proxy named in the new env key `VAULT_TRUSTED_PROXIES`, empty by default.
- v0.7.0: everybody confirms the notice before the login; the server refuses it
  otherwise.
- v0.8.0: the running game always finishes; the run writes no posts. Architecture,
  ADRs, security documents and learnings stay public; roadmap, plans and run notes
  become private.
- Order: at most one version ahead of production (Q-R2).
- Never asked, readings of the orchestrator; an objection is enough: the run does
  not wait for the operator's look after each milestone, only before `rc1`
  (ADR-0029 says after each); and it names a version's package list in its report
  and goes on, although `CLAUDE.md` asks to show the list before delegating; and the next version may be built, but
  its tag waits for the rollout of the last one (the answer to Q-R2 was only "one
  version ahead").

## New open question

**Q40-9** (from Q40-4 B together with Q-R1 A): who gives the signature for an
agent update? Weg A: a secret in the protected `release` environment,
every `v*` tag with a changed agent signs, also one the run set; whoever can push
such a tag can also change the workflow and read the key itself, then sign for
good outside GitHub. Weg B (recommended): an own environment with the operator's
approval, only when the agent changed; the key is out of reach until then, and
workflow changes are looked at before approving. Only the operator may approve,
not the account the run uses. A stolen update key means foreign
programs on every PC. The Android key has the weakness of Weg A today (APK-KEY-1).
Default if open: stop before AU-3, no rc1. Needed before
AU-3 of v0.4.0; the full text is in `docs/planning/v0.4.0-v0.5.0.md`, section 7.

## What only the operator can do

In the order it becomes necessary. T numbers are those of section 8 of each plan.

**Now, for rc24.1, rc25 and `v0.1.0`:**
1. Antrag 03 (schedule window) and the rollout request for rc24.1.
2. FINISH-MEASURE-1 on a Windows PC, about 15 minutes: start a new game in
   Steam and run the PowerShell command from ADR-0032 after 2 minutes and again
   after 5 more; then the same during an update. It only reads and prints no
   names. Without it the PC part of rc25 is not merged, and since rc25 becomes the
   final (Q20-1), **everything after it waits too**.
3. One prefill in production (RC23-FIRST-PREFILL-1).
4. Put the database into the backup job.
5. After the app update: rotate the Library, switch the server once.
6. Roll out rc25; install the agent as a normal Windows user; three days without a
   new fault; then the yes to `v0.1.0`.

**v0.2.0:** 7. trademark search (T2), before the rename. 8. Rename on GitHub in one
sitting (T3), right after the `v0.1.0` tag; the address and app packages wait for
it. 9. One publish rehearsal (T5) and a look at the dev instance (T4), before rc1.
10. Upgrade with a database backup, new app on the phone (T6, T7). Best right after
`v0.2.0-rc1`: create the private repository for the work notes and give the run
access (T8 of the v0.8.0 plan).

**v0.3.0:** 11. look at the privacy page and the first question (T1), then the
rollout, pick a level, check the outgoing hosts for a day (T2, T3).

**v0.4.0:** 12. answer Q40-9, make the two update keys on the own computer, store the
one in use as a secret of the GitHub environment, keep the reserve offline (T7), after AU-1 and before
AU-3. 13. Look at the devices page (T1) and one publish rehearsal (T5), before rc1.
14. Rollout, a Windows PC and a Steam Deck (T2, T3), then pair everything again and
change the shared key (T4). 15. Look at the first self-update (T8).

**v0.5.0:** 16. rollout, set a limit if wanted.

**v0.6.0:** 17. decide about HTTPS for the page: reverse proxy with a trusted
certificate in one Docker network with vault-api, `VAULT_TRUSTED_PROXIES` set (T0).
18. One real login and download (T1), before any tag of v0.7.0.

**v0.7.0:** 19. a second person with an own account (T2), and whether the volume with
the logins belongs into the backup (T3).

**v0.8.0:** 20. the private repository (T8), if not done after `v0.2.0-rc1`. 21. A week with two
windows (T2), GitHub settings (T3), the own full test (T4), Android developer
registration and the application to the signing programme (T5), then the final tag
and the posts (T6).

**v1.0.0:** 22. four weeks of 0.9.0 in production, then the yes.

## Answers

Given by the operator on 2026-12-27, all 33. **Bold** marks an answer that
differs from the recommendation, so the plan text has to follow it.

| ID | Answer | Meaning |
|---|---|---|
| Q-R3 | A | yes, as written; amended the same day by FINISH-SWITCH-1 below |
| FINISH-UNCACHED-1 | A | leave it |
| FINISH-PAUSED-1 | A | finish it too |
| FINISH-SWITCH-1 | **B** | an own switch. Accepted amendment of the exception: exactly one setting "Finish interrupted downloads", on by default, in `config.py` and `settings_store.py`, with a switch in the web and app settings. It covers both behaviours. Behaviour 2 depends on this switch only; the retries still need the miss trigger |
| FINISH-MIXED-1 | **B** | the rules of the PC that is offline; a full download is possible |
| Q20-1 | A | rc25, once it runs in production |
| Q20-2 | A | the four checks |
| Q-R1 | A | the run sets rc tags itself when all is green and no open question blocks the tag; final tags wait for the operator |
| Q-R2 | A | at most one version ahead of production |
| Q40-1, Q50-1, Q60-5 | A | the order as listed |
| Q20-3 | A | rename the organisation to `gamehangarhq` and the repo to `gamehangar`; done by the operator |
| Q20-4 | **B** | `io.github.gamehangarhq.app` |
| Q20-5 | **A** | API, database and both apps, as decided 2026-10-18 |
| Q30-1 | A | a new install sends nothing optional and asks |
| Q30-2 | A | for ever, with a setting in the storage minor |
| Q30-3 | **B** | own store requests at night, only in Full details |
| Q30-4 | A | webhooks keep running and are shown |
| Q40-2 | A | for the logged-on user |
| Q40-3 | A | not signed yet; apply to the free programme before the announcement |
| Q40-4 | **B** | the agent updates itself, signed; two to three more packages |
| Q40-5 | A | Windows, Linux desktop, Steam Deck |
| Q40-6 | A | full rights, each phone removable on its own |
| Q40-7 | A | the agent's own id |
| Q40-8 | A | yes, simple and complete; replaces the decision of 2026-10-18 |
| Q60-6 | **B** | replace the details in the files and move the work notes to a private repository |
| Q50-0 | **C** | yes, but no QR code at all without HTTPS |
| Q50-2 | A | yes, if they agree themselves after a notice |
| Q50-3 | A | account names on the opened card and as a filter |
| Q50-4 | A | yes, two sentences |
| Q60-1 | A | full or limited, one limit |
| Q60-2 | B | the running game finishes, the others wait for the next window |
| Q60-3 | A | no quiet hours |
| Q60-4 | A | failure test before the announcement |
