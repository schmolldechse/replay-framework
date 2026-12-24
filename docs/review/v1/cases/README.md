# v1 review – work cases

This directory turns the findings of the v1 review into independently
reviewable work cases. It is the working plan for the remaining work before
the first release.

- **Analysis baseline:** `epic/v1` at
  `8b58688f1a6e8fedaaba5fa2ba1a9394a68e9dc0` (head of PR #61).
- **Source documents:** [the review](../00-index.md), especially the
  [final report](../10-abschlussbericht.md).
- **Status of this directory:** the analysis and work plan, with an
  implementation status on each case. Cases 006, 007, 021, 034, 038 (Phase 1)
  and 012 are implemented; 022 is implemented and its real-client acceptance
  evidence is recorded, including the transition-barrier and boss-bar
  disconnect fixes documented in its case file.

The cases are written so that a new session can pick one up without reading
the entire review. Each case names its source findings, the current behavior,
the target state, the boundaries, the affected components, a solution
direction, dependencies, acceptance criteria, verification and effort.

---

## 1. Review result in brief

The architecture is sound and the implementation is above average for a
project of this size: virtual observers, exact scene deduplication, a
versioned replay format with digests and features, a fail-fast capture queue,
negative session-local entity IDs, a consistently asynchronous API and a
Studio that consumes only the public API.

The weaknesses are concentrated in three areas:

1. **Operations and lifecycle.** Finished recordings stay in memory; crashed
   recordings are never recovered; workspaces are never deleted; a transient
   database or storage failure destroys a complete recording; one bad packet
   disables capture until restart.
2. **Path independence of playback.** A short forward seek repeats deltas;
   checkpoints miss player profiles, bossbars and effect removals; the start
   checkpoint can enter a viewer world of the wrong dimension; there is no
   test that compares linear playback with a seek.
3. **Release infrastructure and API stability.** License, CI, Maven
   publication, changelog, compatibility policy and golden format files are
   missing; a fresh clone does not build; the central metadata use case throws
   a `ClassCastException`.

The final report's verdict is **CONDITIONAL GO**: the foundation carries
beyond v1, but the current state is not production-ready. The release
condition is Block A plus B1–B4, C1–C3 and D1–D3 of the report. This case plan
implements that condition and adds the P2/P3 work that is cheap to do before
the freeze.

The review documents remain the source of evidence. The cases do not repeat
every table or code citation; they point to the relevant section and add the
current code check.

### 1.1 Consolidation notes

**Overlaps and shared causes.** The 167 individual finding IDs collapse into a
smaller number of causes. The cases follow the causes, not the document
structure:

- **CONC-01 + PERF-05** are both "a finished recording retains too much". The
  leak is the lifecycle cause (case 006); the per-frame index is the size
  cause (case 009).
- **PKT-01 + TEAM-02 + SRC-01 + PRIV-01** share the default-publish branch in
  `PaperCaptureBridge`. Cases 012 (disposition) and 013 (publicity) split the
  mechanism from the policy.
- **PLAY-01/02/03/07/11/14 + PKT-03/05/06/11** are all path-independence
  symptoms. The cursor and harness are case 021; the checkpoint content is
  case 022.
- **ROB-03/04/05 + CONC-02 + API-16** are one resilience theme: transient
  infrastructure failures must not destroy a recording (case 008).
- **API-01/02/03/05/07/08/09/10/11/12/17** are the public API surface and
  contract (cases 028–030).
- **FMT-01/02/03/05 + SVC-01 + ARCH-08/09** are the format freeze and
  extension model (cases 009–011).
- **ARCH-01 + CQ-02** are the adapter duplication (cases 034/035).
- **TEST-01…05 + PLAY-15** are the test gaps; they are distributed to the
  cases that own the behavior, not collected into one "write tests" case.
- **PERF-10/11/13** are runtime resource lifecycle (cases 027/040).

**Relativizations and changes of priority.** The final report sometimes
relativizes a sub-report. The plan follows the final report unless a technical
reason says otherwise:

- **API-06** was P1 in the API report; the final report rates F-27 P2 because
  the feature is additive. The plan keeps the *decision* before v1 and allows
  the implementation to follow (case 031).
- **TEST-05** was P1 in the test report; the final report accepts the manual
  acceptance run for v1 and rates the automated harness P2/P3. The plan uses
  case 041 as the gate and case 042 as the later harness.
- **FID-01** was P1 only if "arena without players" is a v1 promise; the final
  report rates F-16 P2. The plan makes the promise an explicit decision
  (D9) and keeps case 017 P2.
- **REL-04** was P1 in the test report; the final report correctly raises the
  LICENSE part to P0. Case 001 is P0.
- **PKT-03** was P2 in the packet report, but it is part of F-05, which is P1
  because a missing bossbar can break the viewer. Case 022 is P1.
- **ARCH-01** is P2, but the drift check is P1-worthy because it is cheap and
  prevents silent divergence. Case 034 is P1; generation (035) is P3.
- **PERF-06** is P1 to measure and P2 to fix; case 039 reflects that split.
- **TEAM-01** is P2, but **TEAM-02** is P1 through F-04. Case 018 separates the
  pre-v1 isolation from the post-v1 rendering.
- **Maps** were P2 in the packet/source reports; the plan defers them to P3
  with a documented limitation because they are not part of the v1 core
  promise and can be added without a format break (case 019).
- **SRC-05/SRC-06** were P3 in the source report; the plan groups them as P2
  (case 016) because the boundary mismatch is audible in region recordings and
  the coverage/position fix is small. If capacity is tight, case 016 is the
  first P2 to defer; the mismatch is then documented.

**Already done or not actionable.** At the analysis commit none of the code
findings was fixed. Case 001 (license, notices and the reproducible fresh
clone) is implemented on `epic/v1` in the working tree: Apache-2.0, the
third-party notices, a tracked and checksum-pinned wrapper and
`.gitattributes` are in place (PR #62). The case is not marked complete: the real
`git clone`, the GitHub license detection, the viewer image and the in-game
pack check remain manual. Case 006 (terminal recording cleanup) is done
on `fix/006-recording-session-retention` (PR #63): the diagnostics guard,
the single `retire`/`forget` cleanup, the terminal-first ordering and the
capture-state release are in place. The heap check ran on Paper 26.3:
20 region recordings, all `AVAILABLE`, and a `jcmd GC.class_histogram`
shows zero `DefaultRecordingSession`, `SeekPoint` and `RecordingEntry`
instances. Case 007 (crash recovery and workspace cleanup) is done on
`fix/007-crash-recovery-and-workspace-cleanup` (PR #64): startup and periodic
lease recovery, workspace retention, orphan cleanup, publisher work-directory
cleanup and the `keepFailedWork` configuration are in place. The kill/restart
check passed on Paper 26.3. Case 034 (adapter drift check and version
selection) is implemented on
`fix/034-adapter-drift-check-and-version-selection`: the fingerprint
allowlist, the drift test, the provider protocol declarations and the
protocol-first selector are in place. The CI criterion remains pending case
002. Case 038 Phase 1 (early return without active sinks) is implemented on
`fix/038-capture-early-return` (PR #66): `PaperCaptureBridge.capture` returns
before encoding when no recording is active, with a counting-hook test.
Phases 2–4 remain open. Case 021 (path-independent seek) is implemented on
`fix/021-path-independent-seek`: the scheduler cursor keeps the last emitted
delta on incremental seeks, a full rebuild without deltas skips frames at the
checkpoint timestamp, and the `ClientStateProbe` harness passes direct,
backward, random and restart scenarios plus a 200-step property test. The real
adapter-decoder fixture hash remains a 022 extension. Case 022 (checkpoint
completeness) is implemented on `fix/022-checkpoint-completeness`: the
checkpoint policy and coverage contract, all-online player profiles, the
per-world boss-bar reference count, effect capture/removal, the passenger and
leash closure and the playback boss-bar gate are in place. Automated
verification is green; the real-client acceptance is recorded in the case
file, including the transition-barrier state fallback and the synthetic
boss-bar remove on disconnect. Case 012 (capture
disposition) is implemented in the working tree on `epic/v1`: definitions
declare `SCENE`, `RECIPIENT_STATE`, `CONFIGURABLE` or `DISCARD`, the registry
derives capture eligibility, the bridge routes by it, the core rejects control
and unsupported packets, and diagnostics/analysis expose the policy. Automated
verification passed; the two-player manual acceptance remains open. The
review's positive
findings (Argus, deduplication, format versioning, fail-fast queue, viewer
isolation, Studio
as an API consumer) are not cases; they are the baseline that must not
regress. The review's "not verified" items — real-client behavior, S3/SFTP contracts,
performance at runtime — are covered by cases 002 (integration CI), 039
(performance measurement), 041 (manual acceptance) and 042 (end-to-end
harness), not by a single code change.

**Deliberate decisions.** ARCH-05, API-14, API-15, FMT-04, SRC-07 and PRIV-10
are accepted as designed; the compression choice is accepted as measured.
They are listed in §9 so they are not reopened by accident.

**Findings that need a fundamental decision.** D1–D14 in §7. The most
consequential are the API surface (D2), the format freeze (D4), headless state
(D5), storage identity (D6), teams (D7) and the empty-arena promise (D9).

---

## 2. How to read a case

Each case file has the same structure:

| Section | Purpose |
|---|---|
| Priority and rationale | why the case matters for v1, and whether it blocks the release |
| References | the original finding IDs and review sections |
| Current state | what the code does today, with classes and methods |
| Problem | cause, impact and risks |
| Target state | the invariant that must hold after the case |
| Scope and boundaries | what is in and explicitly out |
| Affected components | modules, classes, interfaces and docs |
| Solution direction | a technical recommendation and open decisions |
| Dependencies | other cases and required prior work |
| Acceptance criteria | verifiable conditions |
| Verification | automated and manual tests |
| Effort | S, M, L or XL |

A case is sized as one reviewable pull request where possible. Large cases
(008, 018, 035, 038, 043) are explicitly phased; each phase can be its own PR.

---

## 3. Case overview

Priorities: **P0** release blocker, **P1** must be done before v1, **P2**
worthwhile before v1, **P3** justified candidate for a later release.

| ID | Case | Priority | Effort | Depends on |
|---|---|---|---|---|
| 001 | [License, third-party notices and a reproducible fresh clone](001-license-and-build-reproducibility.md) – implemented, verification pending | P0 | S | – |
| 002 | [CI pipeline and integration test infrastructure](002-ci-and-integration-test-infrastructure.md) | P1 | M | 001 |
| 003 | [API publication, release pipeline and changelog](003-api-publication-and-release-pipeline.md) | P1 | M | 001, 002, 011, 028–030; decisions 031/032/037 |
| 004 | [README, known limitations and privacy notice](004-readme-limitations-and-privacy.md) | P1 | M | 001, 003 (decisions 017–019, 025, 031, 044) |
| 005 | [Operator and contributor documentation, documentation drift](005-operator-and-contributor-documentation.md) | P1 | M | 001, 002, 003 (032/033 coordinate) |
| 006 | [Finished recordings remain reachable in memory](006-recording-session-retention.md) - done | P0 | S | - |
| 007 | [Crash recovery and workspace cleanup](007-crash-recovery-and-workspace-cleanup.md) – done | P0 | M | – |
| 008 | [Recording resilience: lease, finalization and capture isolation](008-recording-resilience.md) | P1 | L | 007, 029 (040 optional) |
| 009 | [Seek index and artifact layout](009-seek-index-and-artifact-layout.md) | P1 | M–L | 010 |
| 010 | [Tolerant format reading and extension reservation](010-format-tolerance-and-extension-reservation.md) | P1 | M | – |
| 011 | [Format freeze and golden compatibility corpus](011-format-freeze-and-golden-corpus.md) | P1 | S–M | 009, 010 |
| 012 | [Capture disposition: scene, recipient state and discard](012-capture-disposition-scene-vs-recipient-state.md) – implemented; manual acceptance pending | P1 | M | – |
| 013 | [Public and private capture policy: effects, chat and broadcasts](013-public-and-private-capture-policy.md) | P1 | M | 012 (014/016 coordinate) |
| 014 | [Region scope for recipient-state packets](014-region-scope-for-recipient-state.md) | P1 | S | 012 |
| 015 | [Observer visibility and world fidelity](015-observer-visibility-and-world-fidelity.md) | P2 | M | 004, 022 |
| 016 | [Capture position and coverage alignment](016-capture-position-and-coverage-alignment.md) | P2 | S–M | 012, 015 |
| 017 | [Particles and explosions without players in range](017-particles-and-explosions-without-players.md) | P2 | M | 016, 036 |
| 018 | [Teams and scoreboard: isolation now, recorded rendering later](018-teams-and-scoreboard.md) | P2 / P3 | L | 012, 022 |
| 019 | [Map contents in the scene](019-map-contents.md) | P3 | M | 010, 022 |
| 020 | [Container sampling below the one-second interval](020-container-sampling.md) | P3 | S | 012 |
| 021 | [Path-independent seek: cursor fix and state-hash tests](021-path-independent-seek.md) – implemented; adapter-decoder fixture hash pending (022) | P1 | M | – |
| 022 | [Checkpoint completeness](022-checkpoint-completeness.md) – implemented; acceptance recorded; transition and disconnect fixes included | P1 | M–L | 021 |
| 023 | [Dimension-safe open and atomic world switch](023-dimension-safe-open-and-world-switch.md) | P1 | S–M | 021, 029 |
| 024 | [Playback teardown and detach](024-playback-teardown.md) | P2 | S | 018, 022 |
| 025 | [Pause and speed: freeze the client simulation](025-pause-and-speed-simulation.md) | P2 | M | 022, 024 |
| 026 | [Playback API atomicity and clock consistency](026-playback-api-atomicity-and-clock.md) | P3 | S–M | 021, 022, 029 |
| 027 | [Playback backpressure and outbound queue bounds](027-playback-backpressure.md) | P2 | M | 026 |
| 028 | [Metadata decoding and unknown keys](028-metadata-decoding-and-unknown-keys.md) | P1 | M | 029 |
| 029 | [API error model and compatibility policy](029-api-error-model-and-compatibility-policy.md) | P1 | M | – |
| 030 | [API ownership, registries and provider lifecycle](030-api-ownership-and-provider-lifecycle.md) | P1 | S–M | 029 |
| 031 | [Headless timeline inspection](031-headless-timeline-inspection.md) | P2 / P3 | L | 026, 029 |
| 032 | [Catalog participants, retention and deletion](032-catalog-participants-retention-and-deletion.md) | P2 | M | 028, 029 |
| 033 | [Deployment security: secrets, permissions and relay limits](033-deployment-security.md) | P2 | S–M | 005 |
| 034 | [Adapter drift check and version selection](034-adapter-drift-check-and-version-selection.md) – implemented, CI pending (002) | P1 | S | 002 |
| 035 | [Adapter generation from shared sources](035-adapter-generation.md) | P3 | L | 034 |
| 036 | [Server hook diagnostics and lifecycle](036-server-hook-diagnostics-and-lifecycle.md) | P2 | S–M | 002 (017 for new targets) |
| 037 | [Open storage and persistence SPI](037-open-storage-and-persistence-spi.md) | P2 / P3 | M | 029, 032 |
| 038 | [Capture hot path and state index](038-capture-hot-path-and-state-index.md) – Phase 1 implemented; phases 2–4 open | P1 / P2 | M | – (012/013 for phases 2–4) |
| 039 | [Checkpoint load on the main thread](039-checkpoint-load-on-main-thread.md) | P1 / P2 | S–M | 002 (022 for the fix) |
| 040 | [Runtime executor and disk cache resilience](040-runtime-executor-and-disk-cache.md) | P2 | M | 007, 008 |
| 041 | [v1 release acceptance run](041-v1-release-acceptance.md) | P1 | M | 001–005, all P0/P1 |
| 042 | [End-to-end test harnesses](042-end-to-end-test-harnesses.md) | P3 | L | 002, 008, 041 |
| 043 | [Simple Voice Chat integration](043-simple-voice-chat.md) | P3 | XL | 010, 029, 032 |
| 044 | [Plugin scene entity API](044-plugin-scene-entity-api.md) | P3 | XS / M | 004, 012, 022, 029 |

The effort values are relative, not estimates in days. **S** is a focused
change, **M** touches several components, **L** is a multi-PR change, **XL**
introduces a new module or subsystem.

---

## 4. Recommended order

The order follows technical dependencies and risk. It is a recommendation, not
a rigid sequence; the parallelization notes in §6 show what can move at the
same time.

### Phase 0 – Unblock and stop the bleeding

| Order | Case | Why first |
|---|---|---|
| 1 | 001 | License and wrapper unblock CI and release; a fresh clone must build. |
| 2 | 006 | The session leak is a deterministic P0; the fix is tiny. |
| 3 | 007 | Crash recovery and workspace cleanup are P0 and independent. |
| 4 | 034 | The drift check and hotfix-safe selector protect every adapter change. |
| 5 | 038 Phase 1 | The early return removes the capture cost on servers without a recording. |
| 6 | 021 | The cursor fix and the state-hash harness unblock the playback correctness work. |

### Phase 1 – v1 correctness and freeze

| Order | Case | Why here |
|---|---|---|
| 7 | 002 | CI must be green before the larger changes; it runs the new tests. |
| 8 | 012 | The capture disposition is the root of the privacy and category findings. |
| 9 | 013 | Public/private effects and chat build on 012. |
| 10 | 014 | Region vitals are a focused P1 and use the recipient-state route. |
| 11 | 022 | Checkpoint completeness uses the 021 harness and fixes the visible seek gaps. |
| 12 | 023 | Dimension-safe open and atomic world switch; uses the 021 operation machinery. |
| 13 | 028 | Metadata decoding and unknown keys are a core API use case. |
| 14 | 029 | The error model and compatibility policy must precede publication. |
| 15 | 030 | Registry ownership and the provider lifecycle must precede publication. |
| 16 | 010 | Format tolerance and extension reservation define the freeze rules. |
| 17 | 009 | The index/artifact layout is the last format decision before the freeze. |
| 18 | 011 | Freeze the versions and add the golden corpus after 009/010. |
| 19 | 008 | Recording resilience is the largest P1; it needs 007. The executor work (040) reduces risk but is not a hard dependency. |
| 20 | 003 | Publish and release only after the API and format are frozen. |
| 21 | 004 | The README, limitations and privacy pages reflect the final decisions. |
| 22 | 005 | Operator/contributor docs and drift fixes; can start earlier, finish here. |
| 23 | 041 | The release acceptance run is the last gate. |

### Phase 2 – v1 hardening (P2, parallel where possible)

These cases improve quality and robustness. They should be scheduled before
v1 if capacity allows; otherwise they are documented as known limitations
with a follow-up issue.

- 015 observer visibility and world fidelity
- 016 capture position and coverage alignment
- 017 particles and explosions without players
- 018 phase 1 teams/scoreboard isolation
- 024 playback teardown
- 025 pause/speed simulation
- 027 playback backpressure
- 032 catalog participants, retention and deletion
- 033 deployment security
- 036 server hook diagnostics and lifecycle
- 038 phases 2–4 capture hot path
- 039 checkpoint load measurement (and fix if needed)
- 040 runtime executor and disk cache

A sensible order inside Phase 2: **015 → 016 → 017** (observer/coverage/hook),
**018 phase 1 → 024 → 025** (scoreboard isolation → detach → tick state),
**032 → 033** (catalog/data protection → deployment hardening),
**036** (hook diagnostics), **038 phases 2–4 → 039 → 040** (capture, checkpoint,
runtime), **027** (playback backpressure) whenever the playback state machine
is free.

### Phase 3 – Post-v1

- 018 phase 2 teams rendering
- 019 map contents
- 020 container sampling
- 026 playback API atomicity and clock
- 031 headless timeline inspection (decision before v1; implementation may follow)
- 035 adapter generation (decision before 26.4)
- 037 open storage/persistence SPI (API/schema decision before v1; extraction may follow)
- 042 end-to-end harnesses
- 043 Simple Voice Chat
- 044 plugin scene entity API

---

## 5. Dependency chains

The important chains are:

```text
001 ──► 002 ──► 003
  │              ▲
  │              ├── 011 ◄── 009 ◄── 010
  │              └── 030 ◄── 029 ◄── 028
  └──► 041

006
007 ──► 008 ──► 041

012 ──► 013
  ├──► 014
  └──► 018 phase 1 ──► 018 phase 2

021 ──► 022 ──► 041
  ├──► 023
  ├──► 015 ──► 016 ──► 017
  └──► 026 ──► 027

034 ──► 035
007 ──► 040
022 ──► 039
```

A few less obvious dependencies:

- **013 needs 012; 014 and 016 should be coordinated.** The "was this public?"
  rule uses the recipient set (014) and the position/coverage rule (016), but
  the policy can be implemented before those refinements; document the
  provisional rule and revisit it when they land.
- **015 needs 022.** The vanish/profile interaction must be consistent with the
  checkpoint profile handling.
- **016 needs 015.** The coverage-based filter uses the coverage computation
  defined in 015.
- **022 needs 021.** The checkpoint fixes are verified by the state-hash
  harness; without it, the fixes cannot be proven path independent.
- **024 needs 018 and 022.** Detach must remove the replay-owned teams and
  bossbars that those cases introduce.
- **025 needs 022 and 024.** The tick state must be checkpointed/restored like
  other ambient state.
- **032 needs 028/029.** Participants and revisions use the metadata service
  and the new exception/event types.
- **037 needs 029/032.** The backend key and schema decisions follow the API
  compatibility policy and the migration discipline.
- **041 needs every P0/P1 case.** It is the release gate, not a parallel task.

---

## 6. Parallelization

Safe parallel groups, assuming the dependencies above are respected:

| Group | Cases | Note |
|---|---|---|
| A | 001, 006, 007, 034 | Independent foundation work; 001 and 034 touch build/adapter, 006/007 touch recording. |
| B | 021, 028, 029, 030 | Playback harness and API work touch different modules; coordinate the public API surface. |
| C | 012, 014, 016 | Capture disposition, region scope and coverage; 012 first, then 014/016 in parallel. |
| D | 010, 009 | Format tolerance and index/layout; 010 first, 009 can start once the rules are agreed. |
| E | 022, 023 | Both use the 021 harness; different playback paths. |
| F | 015, 017, 036 | Observer fidelity, particles and hook lifecycle; 017/036 share the hook, sequence them. |
| G | 032, 033 | Catalog/retention and deployment security; different modules. |
| H | 039, 040 | Checkpoint measurement and runtime executor/cache; different hot paths. |

Conflicts to avoid:

- 012, 013, 016 and 038 all edit `PaperCaptureBridge`; merge them in that
  order or coordinate a single refactor of the capture path first.
- 021, 022, 023 and 026 all edit `PlaybackTimeline`/`PacketScheduler`; stack
  them or assign one owner.
- 028, 029, 030 and 032 all edit the metadata/API surface; freeze the surface
  before 003.
- 009, 010 and 011 all edit `replay-format`; do them as a short stack.
- 018 phase 2 and 024 both edit the resetter/gate; sequence them.

---

## 7. Open fundamental decisions

These decisions should be made explicitly, not by default. Each names the
case that implements it.

| # | Decision | Options and recommendation | Case |
|---|---|---|---|
| D1 | License | MIT vs Apache-2.0. Recommendation: Apache-2.0 for the patent grant and NOTICE mechanism. | 001 |
| D2 | API surface | Keep records and declare them extensible, or move to interfaces; which document-kit packages are public; is the adapter SPI unstable? Recommendation: keep records for v1, publish only the stable document packages, mark the SPI unstable. | 029 |
| D3 | Unknown metadata keys | Fail, drop, or preserve as opaque values. Recommendation: preserve and expose them separately; `values()` stays typed. | 028 |
| D4 | Format freeze | Which track kinds, codec codes and index/checkpoint versions are the v1 baseline; is an extension track reserved? Recommendation: freeze 010/009 and reserve `AUXILIARY`. | 010, 009, 011 |
| D5 | Headless state | Implement in v1 or document as v1.x; expose `startedAt` and tick semantics now. Recommendation: small parts in v1, full reader v1.x if capacity is tight. | 031 |
| D6 | Storage backend identity | Public enum vs open string key. Recommendation: open key before v1; the enum is a source break later. | 037 |
| D7 | Teams/scoreboard | Main board is scene, per-player boards are not; is BELOW_NAME scene? Recommendation: main board scene, per-player boards state/not replayed, BELOW_NAME later. | 018 |
| D8 | Vanish/anti-xray | Record hidden players or exclude them; bypass anti-xray for eyes. Recommendation: `RECORD` by default with an `EXCLUDE` policy; bypass anti-xray. | 015 |
| D9 | Empty-arena promise | Are particles/explosions and mob activity without players a v1 promise? Recommendation: particles/explosions yes if 017 lands; mob AI/random ticks documented as a limit. | 017, 025, 004 |
| D10 | Transient failure policy | New `PUBLISH_PENDING` status vs retryable `FAILED`; how long to keep failed data. Recommendation: explicit pending state, keep failed data 24 h by default. | 008, 007 |
| D11 | Capture fault isolation | Per-packet gap vs fail-closed. Recommendation: isolate packet errors, keep integrity errors global. | 008 |
| D12 | Adapter lifetime | How long adapters remain available; is version-independent playback a goal? Recommendation: document "N releases" and keep adapters; version-neutral state is post-v1. | 031, 004 |
| D13 | Publication target | Maven Central vs GitHub Packages. Recommendation: Maven Central if the group can be verified, otherwise GitHub Packages with a documented repository block. | 003 |
| D14 | v1 feature scope | Teams rendering, maps, voice, headless, adapter generation. Recommendation: defer 018 phase 2, 019, 020, 035, 042, 043, 044; decide 031, 032 and 037 before the freeze. | README §8 |

---

## 8. Deferral recommendations

The review's rule is: do not defer a finding only because it is large. Each
deferral below has a substantive reason, and each deferred item is either
documented as a known limitation or has a concrete follow-up case.

| Case | Recommendation | Reason |
|---|---|---|
| 018 phase 2 (recorded teams) | Post-v1 | Format-compatible, large, and not required for the core v1 promise; phase 1 fixes the live leak and the recording pollution. |
| 019 maps | Post-v1 | Visible but self-contained; a documented limitation is acceptable for v1, and the feature can be added without a format break. |
| 020 container sampling | Post-v1 | A sub-second edge case; the state API is correct at the sampling boundary and the limitation can be documented. |
| 026 playback API atomicity | Post-v1 | Additive semantics; no data corruption, and the current API can document best-effort behavior. |
| 031 headless implementation | Decision before v1, implementation v1.x | Additive and large; `startedAt`/tick semantics must be fixed now. |
| 035 adapter generation | Post-v1, decision before 26.4 | Large structural change; the drift check (034) contains the immediate risk. |
| 037 SPI extraction | Decision before v1, extraction v1.x | The API/schema shape must be decided now; the module move is mechanical and can follow. |
| 042 end-to-end harnesses | Post-v1 | The manual acceptance run (041) covers v1; the harness is a durability investment. |
| 043 voice | Post-v1 | New API, privacy mechanics and a separate plugin; v1 only reserves the format. |
| 044 plugin scene entity API | Post-v1 | A deliberate boundary; documentation is enough for v1. |

Not deferred, despite effort: 008 (recording resilience), 022 (checkpoint
completeness), 029 (API compatibility) and 041 (acceptance). These protect
data, correctness or the public contract and cannot be repaired cheaply after
the release.

---

## 9. Accepted decisions (no case)

The review explicitly accepts these design decisions. They are listed here so
that the mapping is complete and so that a future contributor does not
"fix" them by accident.

| Finding | Decision | Reason |
|---|---|---|
| ARCH-05 | Argus uses Paper/Moonrise internals through a small, version-local reflection surface. | There is no API alternative for neutral observers; the surface is pinned and fails fast. Keep it. |
| API-14 | `PlaybackSpeed` remains a five-value enum. | A `speed(double)` method can be added later without breaking the enum. |
| API-15 | The API uses Paper types (`ItemStack`, `PotionEffect`, `Player`, `World`, `Component`). | This is a Paper plugin framework; headless/neutral state is a separate post-v1 question. |
| FMT-04 | Replays are raw protocol packets and require the recording adapter. | The most faithful and cheapest capture; the limitation is documented and an adapter lifetime promise is added (031/004). |
| SRC-07 | The two-tick recipient-copy window is accepted as a bounded limitation. | The failure mode is rare and documented; a server-tick timestamp is a possible later improvement (016). |
| PRIV-10 | Safe defaults: inspector/editor off, reports local, private messages dropped. | The exception is plugin channel chat, which case 013 fixes. |
| 09b | Keep zstd-3 and one frame per artifact; no dictionary or block container. | Measured: no worthwhile gain; zstd-9 is a later option, zstd-19 only for offline archiving. |
| – | No version-independent playback in v1. | A separate architecture problem; document the adapter lifetime and keep the format reserve. |
| – | No Folia support in v1. | The runtime assumes a single main thread; document it. |

---

## 10. Finding-to-case mapping

Every original finding ID is listed. "Accepted" means the review's decision is
kept without a case; the reason is in §9. Findings that are pointers to
another finding are mapped to the target.

### 10.1 Architecture and code quality (01)

| Finding | Case | Note |
|---|---|---|
| ARCH-01 | 034, 035 | Drift check now, generation post-v1. |
| ARCH-02 | 031, 004 | Headless/version-neutral state decision; adapter lifetime docs. |
| ARCH-03 | 034 | Protocol/range-based adapter selection. |
| ARCH-04 | 036 | Hook diagnostics, attach thread, per-version targets. |
| ARCH-05 | Accepted | Argus internals; see §9. |
| ARCH-06 | 037 | Open storage backend identity. |
| ARCH-07 | 037 | Persistence ports SPI. |
| ARCH-08 | 010, 043 | Extension track reservation; voice consumes it. |
| ARCH-09 | 010 | Codec registry/table. |
| CQ-01 | 005 | Architecture diagram and adapter guide. |
| CQ-02 | 035 | Unused `TypedPacketDefinition`; use or remove during generation. |
| CQ-03 | 001, 002 | License/wrapper; CI. |
| CQ-04 | 001 | Local untracked leftovers; no repository change. |

### 10.2 Packet coverage (02)

| Finding | Case | Note |
|---|---|---|
| PKT-01 | 012 | Viewer-local/control disposition. |
| PKT-02 | 014 | Region scope for vitals/XP. |
| PKT-03 | 022 | Bossbar checkpoint. |
| PKT-04 | 019 | Map contents. |
| PKT-05 | 022 | Mob effects and `hurt_animation`. |
| PKT-06 | 022 | Tab list and profile/spawn order. |
| PKT-07 | 018 | Teams/scoreboard. |
| PKT-08 | 017 | Particles/explosions without players. |
| PKT-09 | 013 | Public system/plugin messages. |
| PKT-10 | 005, 022 | Doc drift; dead difficulty generator. |
| PKT-11 | 022 | Passenger/leash closure. |
| PKT-12 | 025 | Tick state. |

### 10.3 Originality and sources (03)

| Finding | Case | Note |
|---|---|---|
| FID-01 | 017 | Particles/explosions without players. |
| FID-02 | 015 | Pointer to SRC-04 (anti-xray). |
| FID-03 | 019 | Map contents. |
| FID-04 | 018 | Teams. |
| FID-05 | 004, 044 | Document the boundary; API post-v1. |
| FID-06 | 013 | Public announcements/titles. |
| FID-07 | 015 | Coverage corners/grace period. |
| FID-08 | 020 | Container sampling. |
| FID-09 | 025 | Tick freeze/rate. |
| SRC-01 | 013 | Public/private effects. |
| SRC-02 | 022 | Bossbar union/remove. |
| SRC-03 | 015 | Vanish/hidePlayer. |
| SRC-04 | 015 | Anti-xray. |
| SRC-05 | 016 | Coverage vs region filter. |
| SRC-06 | 016 | Entity sound position. |
| SRC-07 | Accepted | Two-tick window; see §9/016. |
| SRC-08 | 015 | Observer side effects/docs. |
| SRC-09 | 015 | Advancement/UUID side effects. |
| SRC-10 | 015 | `tracking-range-y`. |

### 10.4 Playback (04)

| Finding | Case | Note |
|---|---|---|
| PLAY-01 | 021 | Incremental seek cursor. |
| PLAY-02 | 022 | Tab list/profile completeness. |
| PLAY-03 | 022 | Bossbar checkpoint. |
| PLAY-04 | 023 | Start dimension. |
| PLAY-05 | 023 | Atomic world switch. |
| PLAY-06 | 024 | Failure detach. |
| PLAY-07 | 022 | `SceneModel` remove. |
| PLAY-08 | 018 | Live scoreboard isolation. |
| PLAY-09 | 025 | Pause/speed simulation. |
| PLAY-10 | 019, 022 | Maps; block destruction checkpoint. |
| PLAY-11 | 021 | Same-timestamp boundary. |
| PLAY-12 | 026 | API atomicity. |
| PLAY-13 | 026 | Clock publication. |
| PLAY-14 | 022 | Passenger/leash edge. |
| PLAY-15 | 021, 022, 002 | State-hash harness, generator matrix, CI. |
| PLAY-16 | 024 | Weather/border detach. |

### 10.5 Teams / issue #15 (05)

| Finding | Case | Note |
|---|---|---|
| TEAM-01 | 018 | Phase 2 rendering. |
| TEAM-02 | 012 | Stop recording scoreboard packets per recipient. |
| TEAM-03 | 018 | Phase 1 live-scoreboard isolation. |
| TEAM-04 | 018 | Phase 1 resetter cleanup. |
| TEAM-05 | 018 | Phase 1 remove unused policy list. |
| TEAM-06 | 018 | Phase 2 design (sampling, not per-recipient). |
| TEAM-07 | 018 | Phase 2 BELOW_NAME. |
| TEAM-08 | 018 | Phase 1 documentation of the board policy. |

### 10.6 Performance, concurrency and robustness (06)

| Finding | Case | Note |
|---|---|---|
| PERF-01 | 038 | Early return without active sinks. |
| PERF-02 | 038 | Payload copies. |
| PERF-03 | 038 | Global capture lock. |
| PERF-04 | 038 | State index O(n)/semantics. |
| PERF-05 | 009 | Seek points/index. |
| PERF-06 | 039 | Checkpoint main-thread load. |
| PERF-07 | 038 | Main-thread encoding/MD5. |
| PERF-08 | 036 | Attach on main thread. |
| PERF-09 | 009 | Artifact explosion/upload. |
| PERF-10 | 040 | Runtime executor/AbortPolicy. |
| PERF-11 | 027 | Playback backpressure. |
| PERF-12 | 038 | BlockStates per-tick rebuild. |
| PERF-13 | 040 | Disk cache restart. |
| PERF-14 | 038 | Queue budget/signals. |
| CONC-01 | 006 | Session leak. |
| CONC-02 | 008 | Shutdown checkpoint join. |
| CONC-03 | 040 | `runAndWait` timeout. |
| CONC-04 | 040 | Small lifecycle races. |
| ROB-01 | 007 | Recovery wiring. |
| ROB-02 | 007 | Workspace cleanup. |
| ROB-03 | 008 | Lease retry/DB timeouts. |
| ROB-04 | 008 | Re-publish/idempotent finalization. |
| ROB-05 | 008 | Capture fault isolation. |
| ROB-06 | 007 | Shutdown failure persistence. |
| ROB-07 | 007 | Salvage deferred/documented. |

### 10.7 API, format and privacy (07)

| Finding | Case | Note |
|---|---|---|
| API-01 | 028 | Metadata decode. |
| API-02 | 028 | Unknown keys. |
| API-03 | 029 | Exception hierarchy. |
| API-04 | 003 | Maven publication. |
| API-05 | 029 | Compatibility policy. |
| API-06 | 031 | Headless state. |
| API-07 | 030 | Registry ownership. |
| API-08 | 030 | Provider visibility. |
| API-09 | 029 | Nullability. |
| API-10 | 029 | Request patterns. |
| API-11 | 029 | Session completion. |
| API-12 | 029 | Document kit/SPI surface. |
| API-13 | 032 | Participant search. |
| API-14 | Accepted | Speed enum; see §9. |
| API-15 | Accepted | Paper types; see §9. |
| API-16 | 008 | Marker persistence. |
| API-17 | 029, 005 | Getting-started/examples. |
| FMT-01 | 010 | Tolerant track/file decode. |
| FMT-02 | 011 | Golden corpus. |
| FMT-03 | 011 | Freeze/version rules. |
| FMT-04 | 031, 004 | Adapter lifetime docs. |
| FMT-05 | 010, 043 | Extension track concept. |
| FMT-06 | 009 | Seekable compression; deferred within the case. |
| FMT-07 | 009 | Checkpoint file count. |
| FMT-08 | 037, 032 | Open enums; actor/origin. |
| FMT-09 | 005 | Manifest example. |
| FMT-10 | 009 | Manifest checksum. |
| PRIV-01 | 013 | Channel chat. |
| PRIV-02 | 032 | Retention. |
| PRIV-03 | 032 | Data subject rights. |
| PRIV-04 | 033 | Secrets. |
| PRIV-05 | 032 | Revision actor. |
| PRIV-06 | 043 | Voice consent. |
| PRIV-07 | 033, 005 | Permissions. |
| PRIV-08 | 033 | Relay limits. |
| PRIV-09 | 004 | Privacy page. |
| PRIV-10 | Accepted | Safe defaults; see §9. |

### 10.8 Tests and release (08, 08a)

| Finding | Case | Note |
|---|---|---|
| TEST-01 | 011 | Golden files. |
| TEST-02 | 021 | Path independence. |
| TEST-03 | 002 | PostgreSQL/S3/SFTP in CI. |
| TEST-04 | 002 | Studio 26.3 matrix. |
| TEST-05 | 041, 042 | Manual acceptance now; harness post-v1. |
| TEST-06 | 034 | Test quality/drift. |
| TEST-07 | 039 | Performance tests. |
| TEST-08 | 042 | Viewer E2E. |
| TEST-09 | 002 | Silent skips. |
| REL-01 | 002 | CI. |
| REL-02 | 001 | Wrapper JAR. |
| REL-03 | 003 | Release/artifacts. |
| REL-04 | 001 | License/NOTICE. |
| REL-05 | 001 | `.gitattributes`. |
| REL-06 | 005 | Offline library path. |
| REL-07 | 004, 005 | PostgreSQL mandatory. |
| REL-08 | 003, 011 | Changelog/migrations. |
| REL-09 | 002, 005 | Bun/toolchain. |
| REL-10 | 003, 005 | Javadoc warnings. |

### 10.9 Presentation and voice (09, 09b)

| Finding | Case | Note |
|---|---|---|
| DOC-01 | 001 | License. |
| DOC-02 | 003 | Release/API artifacts. |
| DOC-03 | 004 | README. |
| DOC-04 | 004 | Known limitations. |
| DOC-05 | 003 | Changelog/compatibility. |
| DOC-06 | 005 | Doc/code drift. |
| DOC-07 | 005 | Operator setup. |
| DOC-08 | 005 | CONTRIBUTING. |
| DOC-09 | 004 | Repository presence. |
| DOC-10 | 004 | Privacy. |
| DOC-11 | 004 | Positioning. |
| SVC-01 | 010 | Format reserve. |
| SVC-02 | 043 | Auxiliary API. |
| SVC-03 | 043 | Scope/participants. |
| SVC-04 | 043 | Client UUID. |
| SVC-05 | 032, 043 | Delete event. |
| SVC-06 | 043 | Voice module. |
| SVC-07 | 043 | Prototype questions. |

### 10.10 Consolidated findings F-01…F-42

| Finding | Case(s) |
|---|---|
| F-01 | 006, 009 |
| F-02 | 007 |
| F-03 | 001, 002, 003 |
| F-04 | 012, 013 |
| F-05 | 021, 022 |
| F-06 | 023 |
| F-07 | 008 |
| F-08 | 028, 029, 030 |
| F-09 | 009, 010, 011 |
| F-10 | 014 |
| F-11 | 038 |
| F-12 | 039 |
| F-13 | 018 |
| F-14 | 034, 035 |
| F-15 | 002, 021, 022, 041 |
| F-16 | 017 |
| F-17 | 019 |
| F-18 | 022 |
| F-19 | 015 |
| F-20 | 015 |
| F-21 | 024 |
| F-22 | 025 |
| F-23 | 031, 004 |
| F-24 | 034 |
| F-25 | 036 |
| F-26 | 037 |
| F-27 | 031 |
| F-28 | 032 |
| F-29 | 032, 033 |
| F-30 | 005 |
| F-31 | 038 |
| F-32 | 027, 040 |
| F-33 | 009 |
| F-34 | 010 |
| F-35 | 004, 044 |
| F-36 | 001, 002 |
| F-37 | 018, 035 |
| F-38 | 013 |
| F-39 | 016 |
| F-40 | 026 |
| F-41 | 020 |
| F-42 | 015 |

---

## 11. Definition of done for this case plan

- [x] Every original finding ID from documents 01–09b appears in §10.
- [x] Every case has a priority, effort, dependencies and acceptance
      criteria.
- [x] The recommended order respects the dependency chains in §5.
- [x] The open decisions in §7 are assigned to cases.
- [x] The deferrals in §8 have a reason and a documentation path.
- [x] The accepted decisions in §9 are visible so they are not reopened
      accidentally.
- [x] No case requires reading the entire review to be started.
- [x] The case boundaries do not overlap in a way that would cause two PRs to
      edit the same code without coordination (see §6).

## 12. Release recommendation

The v1 release should not be cut from the current state. The minimum credible
release set is:

**P0:** 001, 006, 007.

**P1:** 002, 003, 004, 005, 008, 009, 010, 011, 012, 013, 014, 021, 022, 023,
028, 029, 030, 034, 038 (Phase 1), 041.

**P1 measurement:** 039.

**Decisions before the API/format freeze (regardless of the case priority):**
the v1 scope decision in 031 (headless), the participant API decision in 032
and the backend-identity decision in 037. The implementation of 031/037 may
follow; 032 may ship in v1 or be documented as a post-v1 addition.

**P2 if capacity allows:** 015, 016, 017, 018 (Phase 1), 024, 025, 027, 032,
033, 036, 040.

The remaining P2/P3 cases are documented as post-v1 work. The release is
credible when the manual acceptance run (041) passes on both Paper versions
and the known limitations page matches the actual behavior. The detailed
release criteria remain the "Definition of Done" in
[10-abschlussbericht.md §16.7](../10-abschlussbericht.md#definition-of-done-für-v1).
