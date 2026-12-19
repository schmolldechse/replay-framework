# 022 – Checkpoint completeness

## Priority and rationale

**P1 – must be done before v1.**

A checkpoint is supposed to be a complete reconstruction of the scene at its
barrier. It is not: player profiles are limited to players in the coverage
chunks, bossbars have no generator, mob effects are written but never removed,
and passengers/leash holders at the coverage edge can lose their binding. A
seek therefore produces a different state than linear playback. This is the
core promise of the playback system.

## References

- Review: [PLAY-02](../04-wiedergabe.md#play-02--checkpoint-tablist-enthält-nur-spieler-in-der-coverage-spieler-spawn-ohne-profil-nach-seek),
  [PLAY-03](../04-wiedergabe.md#play-03--bossbars-fehlen-in-checkpoints-obwohl-sie-als-checkpoint-relevant-klassifiziert-sind),
  [PLAY-07](../04-wiedergabe.md#play-07--recordedplayers-und-scene-api-sind-pfadabhängig),
  [PLAY-14](../04-wiedergabe.md#play-14--passagierleinenhalter-außerhalb-der-checkpoint-chunks),
  [PKT-03](../02-paketabdeckung.md#pkt-03--bossleisten-kein-checkpoint-in-regions-recordings-gar-nicht),
  [PKT-05](../02-paketabdeckung.md#pkt-05--falsch-deklarierte-verteilung-mob-effekte-und-hurt_animation),
  [PKT-06](../02-paketabdeckung.md#pkt-06--tab-liste-nach-seek-unvollständig-infospawn-reihenfolge-über-tracks-unbelegt),
  [PKT-11](../02-paketabdeckung.md#pkt-11--checkpoint-generator-weicht-vom-vanilla-pairing-ab-fahrzeug-außerhalb-coverage),
  [SRC-02](../03-originaltreue-quellen.md#src-02--bossbars-werden-als-vereinigung-der-spielersichten-aufgezeichnet-das-remove-eines-spielers-löscht-die-bar-für-den-zuschauer),
  [PLAY-10](../04-wiedergabe.md#play-10--dauerhafte-zustände-aus-ephemeren-oder-viewer-lokalen-paketen-fehlen-nach-seek).
- Consolidated: F-05, F-15 (T3).

## Current state

- `Paper26_*SnapshotProvider.addEntityPackets` iterates `level.getAllEntities()`
  and only includes entities in the selected checkpoint chunks. It builds
  `player_info_update` from the players in those chunks, not from the server
  player list. A player outside the coverage has no profile at the barrier.
- `ArgusWatch` publishes `player_info_remove` for departures but never
  publishes a profile when a player enters coverage.
- `resetView` removes all replay tab-list entries on every full rebuild.
- A player spawn without a preceding profile is discarded by the vanilla
  client ("Server attempted to add player prior to sending player info").
- `boss_event` is `stateful`, `GLOBAL_STATE`, `checkpointRelevant`, but
  `addGlobalPackets` has no bossbar generator. A seek removes the bar; later
  updates target an unknown UUID. The client may disconnect.
- `update_mob_effect`/`remove_mob_effect` are classified `BROADCAST`; the eye
  rarely receives them, player copies are dropped, and the checkpoint writes
  effects without a remove. Effects accumulate until the next seek.
- `set_passengers` is written only for the vehicle, not for the passenger, and
  only if the vehicle is in the checkpoint chunks. A vehicle just outside the
  coverage loses the binding after a seek.
- `SceneModel` processes `player_info_update` but not `player_info_remove`, so
  `players()` keeps names forever and falls back to UUID strings after a seek.
- `CheckpointAssembler.validateGeneratorMatrix` checks that every
  checkpoint-relevant descriptor has a *family*, not that a generator exists.
- Block destruction progress is ephemeral and not in a checkpoint; a linear
  viewer sees a crack, a seek does not (PLAY-10). This is a smaller item and
  can be a sub-task.

## Problem

- A player visible in linear playback can be invisible after a seek.
- Bossbars disappear or cause a client disconnect after a seek.
- Mob effects are stale and never removed.
- Passengers/leashes can detach at the coverage edge.
- `recordedPlayers()`/`players()` depends on the path.
- There is no test that catches a missing generator.

## Target state

- For every checkpoint barrier, the reconstructed stream contains a
  `player_info_update` for every player entity that appears in the checkpoint
  or in the deltas, before its `add_entity`.
- The tab list at a barrier contains all relevant players, not only those in
  the coverage chunks.
- Bossbars active at the barrier are fully re-created; updates for unknown IDs
  are dropped by the bridge; the set of active bars matches linear playback.
- Mob effects are part of the scene state and are removed when they expire;
  `hurt_animation` is not misclassified.
- Passengers and leash holders are included transitively in the checkpoint
  selection.
- `SceneModel` removes players on `player_info_remove`; `recordedPlayers()` is
  path independent.
- A generator-matrix test fails when a checkpoint-relevant descriptor has no
  generator (or is explicitly marked delta-only).
- Block destruction progress is either checkpointed or documented as a
  delta-only visual.

## Scope and boundaries

**In scope**

- Player profile/tab-list checkpoint and the `SceneModel` remove handling.
- Bossbar sampling/checkpoint and the unknown-ID bridge filter.
- Mob effect classification/removal and `hurt_animation`.
- Passenger/leash closure.
- The generator-matrix test and the barrier invariant test.
- Block destruction checkpoint (small sub-task) or an explicit delta-only
  decision.

**Out of scope**

- Teams/scoreboard (case 018).
- Maps (case 019).
- Dimension/world switch (case 023).
- The cursor fix and state-hash harness (case 021), which this case uses.
- Region scope for vitals (case 014).

## Affected components

- `paper-26_*/.../checkpoint/Paper26_*SnapshotProvider.java`.
- `paper-common/.../checkpoint/CheckpointAssembler.java`,
  `PacketCheckpointFamily.java`.
- `paper-common/.../argus/ArgusWatch.java`.
- `paper-common/.../playback/scene/SceneModel.java`,
  `paper-26_*/.../playback/Paper26_*SceneDecoder.java`.
- `paper-common/.../playback/PaperPlaybackBridge.java` (unknown bossbar IDs).
- `paper-26_*/.../definition/effect/Id009BossEvent...`,
  `Id135UpdateMobEffect...`, `Id079RemoveMobEffect...`,
  `Id043HurtAnimation...`.
- `paper-26_*/.../definition/entity/Id109SetPassengers...`.
- `docs/playback.md`, `docs/recording-tracks.md`.

## Solution direction

1. **Profiles.** Build the checkpoint tab list from `PlayerList` (all listed
   players relevant to the recording), not from the entity chunks. Add a
   profile when a player enters coverage in the delta stream if it is missing.
   `SceneModel` must process `player_info_remove`.
2. **Bossbars.** Maintain the active bossbar set during recording (from the
   ear stream or a server sample) and emit a full ADD for each active bar in
   the `GLOBAL_STATE` checkpoint. Add a bridge filter that drops updates for
   IDs the viewer does not know.
3. **Effects.** Either sample entity effects like player effects and write
   them to the scene/state track with remove events, or remove effects from
   the checkpoint (they are only visible through metadata). The first is more
   correct for the API; the second is cheaper. Decide with the API contract.
4. **Passengers/leash.** Include the transitive vehicle/passenger/leash-holder
   hull in the selection, and emit `set_passengers` for the passenger side as
   Vanilla does.
5. **Generator matrix.** Extend `validateGeneratorMatrix` or add a test that
   every `checkpointRelevant` descriptor has a generator in the snapshot
   provider or an explicit `deltaOnly` marker. This is the test that would
   have caught the bossbar gap.
6. **Barrier invariant.** Using the case 021 harness, assert
   `fold(checkpoint(n) + deltas(n..T)) == fold(checkpoint(0) + deltas(0..T))`
   for every barrier and a set of T.
7. **Block destruction.** Add the current progress to the checkpoint
   (`CaptureStateIndex`), or document that a crack is not restored after a
   seek. Recommendation: add it; it is small.

**Open decisions**

- Entity effects: sample into the scene/state or remove from the checkpoint.
- Bossbar source: ear stream aggregation vs server-side `ServerBossEvent`
  sampling. Sampling is more neutral; aggregation is cheaper. The review
  prefers sampling.
- Whether the tab list is "all online players" or "all players relevant to the
  recording". The latter is smaller and matches the scene.

## Dependencies

- Case 021 (state-hash harness) should land first; this case uses S2/S8/S9.
- Case 014 (subject position) helps the profile/coverage logic.
- Case 018 (teams) adds a `TEAMS` family after `GLOBAL_STATE`; coordinate the
  checkpoint order.
- Case 041 verifies the result manually.

## Acceptance criteria

- [x] For every `add_entity(PLAYER)` in a checkpoint or delta, a profile
      precedes it.
- [x] The tab list at a barrier matches the linear tab list at that time.
- [x] A seek into a bossbar fight shows the bar with the correct progress; no
      update for an unknown ID reaches the client.
- [x] A mob effect that expires during linear playback is gone after a seek to
      the same time.
- [x] A passenger/leash pair at the coverage edge keeps its binding after a
      seek.
- [x] `SceneModel.players()` and `recordedPlayers()` are path independent.
- [x] The generator-matrix test fails when a generator is missing.
- [x] The barrier invariant holds for all barriers of the fixture.

## Verification

- Automated: S2, S8, S9; a bossbar state-machine test; an effect expiry test; a
  passenger-edge test; `SceneModelTest` remove; the generator-matrix test.
- Manual: record a wither fight, a player joining outside the region and
  entering, a mob effect, a boat with a passenger at the edge; play linearly
  and seek; compare.

## Implementation status (2026-12-15)

**Implemented on `fix/022-checkpoint-completeness`; automated verification is green and the real-client acceptance evidence is recorded below.**

### Cause and solution

The checkpoint was an ad-hoc chunk snapshot, not a projection of the state
model the delta stream describes. The fix makes that contract explicit:

- `PacketClassification` has a `CheckpointRestore` policy: `SNAPSHOT`
  descriptors need a checkpoint family and a declared generator;
  `DELTA_ONLY` descriptors stay checkpoint-relevant for seek reconstruction
  but are never written into a checkpoint.
- `SnapshotSource.coverage()` declares the generated descriptor identifiers.
  `CheckpointAssembler` validates every `SNAPSHOT` descriptor against it at
  adapter start and rejects stale or unknown coverage entries.
- Player profiles are built once per checkpoint from the server `PlayerList`,
  not from the chunk selection. `SceneModel` handles `player_info_remove`.
- Boss bars are folded into a per-world active set with reference-counted
  recipients. The checkpoint writes a full add per active bar; the playback
  resetter drops updates/removals for IDs the viewer does not know.
- `update_mob_effect`/`remove_mob_effect` are captured from the affected
  player or the vehicle's passengers and merged by entity and effect;
  `remove_mob_effect` is delta-only. `hurt_animation` is viewer-local
  feedback and is discarded.
- Checkpoint entity selection closes transitively over vehicles, passengers,
  leash holders and leashed entities.
- Block destruction remains a delta-only, documented transient visual.

### Verification performed

- `:replay-adapter:paper-common:test` green, including the new
  `CheckpointAssemblerTest`, `BossBarCaptureStateTest`,
  `EntitySelectionTest`, `SceneModelTest` and the adapter drift check.
- `:replay-adapter:paper-26_2:test` and `:replay-adapter:paper-26_3:test`
  green, including the checkpoint fixture tests, the profile/boss-bar
  ordering test, the scene decoder removal test and the view resetter gate.
- `:replay-core:test` and `:replay-runtime-paper:test` green.
- `.\gradlew.bat build --continue` successful (147 tasks).
- The adapter drift allowlist was reviewed and its fingerprints updated for
  the intentionally changed shared/version-specific files.
- `Paper26_2SnapshotProviderTest` and `Paper26_3SnapshotProviderTest` cover
  the online-player state fallback; `BossBarCaptureStateTest` covers
  last-recipient removal. The bridge and version hooks compile for both
  adapters.

### Real-client acceptance (2026-12-15)

Two recordings were made on a Paper 26.3 server with two accounts, then read
back from local storage and decoded. Both manifests and every checkpoint and
segment were valid; all file SHA-256 digests matched.

**A, `e6e987c9-2504-43af-9a44-0d042c3a5d10`** (125.063 s, 39 tracks, five
checkpoints): the `fight` boss bar carries the correct progress in every
checkpoint, `stale` is gone after its remove, speed is present at 0:30 and
gone at 1:00, jump boost is present at 1:00 and gone at 1:30, and the boat
keeps its villager through the entity reload after the dimension change. The
`damage_event` at 0:20 is captured; `hurt_animation` is absent as intended for
viewer-local feedback. At 1:30 and 2:00 the Overworld scene contains the
subject, the Nether scene contains the recorder, and the boss bar is written
in both world checkpoints.

**B, `63a718d7-a484-4f0a-8205-5150a8fdd919`** (100.026 s, 10 tracks, four
checkpoints): the subject is outside the region at 0:00 and 0:30, inside at
1:00, and outside again at 1:30. The intended boat/villager pair moves from
the coverage edge to `2.5,100,2.5` and keeps its `set_passengers` binding.

The temporary coordinator was not part of the repository. Its cleanup kept a
stale Bukkit entity reference across the A dimension change, so B also
contains the earlier boat/villager pair at `2.5`. That extra pair is test
noise, not a replay failure; the intended B pair is the one at the edge with
UUID `fbbbf36a-7a0e-4b4c-bd3b-92a5da1cb3de`. A clean rerun was not required
for this change.

### Follow-up edge checks

Two diagnostic recordings reproduced the edge cases that were still open
after the first acceptance run.

**Transition barrier, `419ea3d8-b6c5-4058-87af-a6653fc154ff`** (22.047 s,
five checkpoints): both players were moved into the Nether one tick before a
5-second barrier and returned two ticks after it. The moving player's state
track was empty at the barrier even though a state frame existed just before
it: ABissl at 10.00 s vs. checkpoint 10.048 s, Voldechse at 15.00 s vs.
15.047 s, and ABissl at 20.00 s vs. 20.047 s. The snapshot provider now
includes the state of online players that no selected checkpoint chunk
covers, so these state tracks no longer depend on the destination eye having
opened.

**Boss-bar disconnect, `5c6df32d-ba4e-4f36-a796-cff6721d64b9`** (6.086 s,
four checkpoints): a probe bar was shown only to the subject, which was then
kicked. The checkpoint at 2.077 s contained the bar, the checkpoint at
4.177 s did not, and the replay contained no remove packet. Capture now
publishes a synthetic remove when the last recipient disconnects without one.

The post-fix diagnostic rerun confirmed both fixes:

- **C, `f9454c6b-94e3-44d9-8cd3-2f66ed403d5c`** (22.081 s, five checkpoints):
  both player state tracks contain their four frames at every periodic
  barrier, including the barriers that coincided with the dimension changes.
- **D, `8fb52772-3343-4cff-8d0f-1cfe2423b1eb`** (6.080 s, four checkpoints):
  the probe bar is in the 2.069 s checkpoint and is removed by a synthetic
  `boss_event` remove at 3.125 s; the 4.069 s checkpoint no longer contains
  it. Linear playback and a seek after the disconnect now agree.

All 138 and 111 artifact files passed their SHA-256 checks.

### Remaining work

The tab-list criterion is covered by the full profile packet in every
checkpoint, sampled from the server `PlayerList`; no separate `tab_list`
packet is captured by design.

The real 26.2 artifact in `replay-runtime-paper/run/replay-backup-2026-11-27`
was not folded by a committed fixture test. The adapter-level checkpoint
fixture and the 021 state-hash harness remain the reproducible automated
base.

The scene entity of a moving player can still arrive in the delta just after
a barrier that coincides with a dimension change, if the destination eye has
not opened yet. The subject state is now complete; the scene follows the
linear stream's own packet order.


## Effort

**M–L** – several focused fixes plus the invariant tests. Split into a
profile/tab-list PR, a bossbar/effect PR and a pairing/edge PR if needed.
