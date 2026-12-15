# 013 – Public and private capture policy: effects, chat and broadcasts

## Priority and rationale

**P1 – must be done before v1.**

The "ears" path treats every per-player packet as an objective scene event. A
plugin that calls `player.playSound` for twenty players produces twenty sounds
at twenty positions; a private "kill confirmed" sound becomes part of the
scene; plugin channel chat with the standard chat type is recorded as public
chat. At the same time, public plugin broadcasts and titles are missed. The
result is an acoustically and socially wrong scene plus a privacy problem in
the default configuration.

## References

- Review: [SRC-01](../03-originaltreue-quellen.md#src-01--ohr-pakete-unterscheiden-nicht-zwischen-öffentlich-und-privat-pro-spieler-gesendete-plugin-effekte-werden-vervielfacht),
  [PRIV-01](../07-api-format-datenschutz.md#priv-01--plugin-kanalchat-staff-party-team-proximity-chat-wird-als-öffentlicher-chat-aufgezeichnet),
  [PKT-09](../02-paketabdeckung.md#pkt-09--öffentliche-system-plugin-nachrichten-und-broadcast-titel-fehlen),
  [FID-06](../03-originaltreue-quellen.md#fid-06--öffentliche-plugin-ansagen-broadcast-text-titles-actionbar-werden-nicht-aufgezeichnet),
  [F-04](../10-abschlussbericht.md#f-04--kategoriegrenzen-werden-bei-spielerverbindungen-nicht-eingehalten).
- Consolidated: F-04 (b, c), F-38.

## Current state

- `PaperCaptureBridge.capture` publishes every `recordedFromPlayers()` packet.
  For a `PLAYER_ONLY` sound, the identity is the payload; `CraftPlayer.playSound`
  uses a per-call random seed, so twenty recipients produce twenty distinct
  payloads and twenty scene frames.
- `RecipientCopyMerger` only merges identical copies of one event. It does not
  answer "was this event public?".
- Private sounds (`playNotifySound`, "kill confirmed") and private particles
  are indistinguishable from public ones and end up in `WORLD`.
- `PublicChat` treats a chat message as public unless the vanilla chat type is
  `MSG_COMMAND_*` or `TEAM_MSG_COMMAND_*`. Paper plugins implement channel chat
  with `AsyncChatEvent` and the standard chat type; a staff/party message to a
  subset is therefore recorded as world-wide public chat.
- Public plugin announcements (`Bukkit.broadcast`, `/tellraw @a`, raid
  announcements) and titles are not recorded because they are not in the
  system-chat whitelist (`death.`, join/leave, advancement).
- `docs/recording.md` says chat is included by default; there is no warning
  about plugin channel chat.

## Problem

- The scene is not neutral: private feedback and per-player effects are
  multiplied and spatialized.
- Confidential staff/party chat can be shown to every replay viewer.
- Public announcements are missing, so the replay is incomplete in the other
  direction.
- Replay size grows with player count for effects that should be one event or
  none.

## Target state

- **Publicity is decided, not assumed.** The server-sends hook is the
  authority for broadcasts. An ear copy is accepted as scene only if:
  - the hook saw the same event, or
  - the definition is explicitly marked as "ear-only scene" (explosion,
    particles, global level event) and a plausibility rule holds (e.g. at
    least two recipients or a position within several recipients' range).
- A packet that only one player received and that did not pass through a
  broadcast path goes to that player's `STATE` track as perspective
  information, or is discarded according to policy.
- Chat is public only when the message was actually delivered to all relevant
  players (or to all online players) or uses a vanilla public chat type.
  Channel chat is private by default.
- Public system messages and titles can be captured through an explicit policy
  or an API call, without turning all plugin messages public.
- The behavior is configurable (`CapturePolicy`), documented, and covered by
  tests with mixed server/player copies.

## Scope and boundaries

**In scope**

- Public/private classification for sounds, particles, level events, bossbars
  (the bossbar part is detailed in case 022) and chat.
- The interaction between the server-sends hook and recipient copies,
  including the ordering window (the ear copy can arrive before the hook).
- A `CapturePolicy` option for private effects (`DROP`, `STATE`, `SCENE`) and
  chat visibility.
- Public plugin announcements/titles via recipient-count or an explicit API.
- Documentation and tests.

**Out of scope**

- The scene/recipient/discard disposition engine itself (case 012).
- Region scope filtering (case 014).
- Teams rendering (case 018).
- Voice chat (case 043).
- A full chat moderation system; this is about capture visibility.

## Affected components

- `PaperCaptureBridge.capture` / `publishSent` and `ServerSends`.
- `RecipientCopyMerger`, `RecipientCopies`, `CapturePolicy`.
- `replay-adapter/paper-26_*/.../chat/PublicChat.java`,
  `Id066PlayerChatPacketDefinition`, `Id124SystemChatPacketDefinition`.
- `Id119SoundPacketDefinition`, `Id118SoundEntityPacketDefinition`,
  `Id048LevelParticlesPacketDefinition`, `Id009BossEventPacketDefinition`.
- `replay-api/.../recording/CapturePolicy.java`.
- `docs/recording.md`, `docs/capture-source-policy.md`,
  `docs/privacy.md` (case 004).

## Solution direction

1. **Window the ear copies.** Buffer a player-only effect for one tick (or
   until the server tick ends) and decide after the hook had a chance to
   report the broadcast. The review suggests using the server tick of sending
   rather than the Netty write tick; that also helps the two-tick window.
2. **Authority rule.** If the hook reported the same identity, it is public:
   one scene frame. If not, apply the definition's `earOnly` policy and the
   recipient count/range rule. Otherwise route to `STATE` or drop.
3. **Chat.** Default to public only for vanilla public chat types or when the
   message was delivered to all online players in the same tick. Add
   `CapturePolicy.chatVisibility(Predicate<ChatContext>)` with sender,
   recipients and chat type. Document the default.
4. **Public announcements.** Count identical payloads across recipients; if
   all online players (or all recording participants) received it, treat it as
   public. Add an explicit `session.announce(Component)` for integrations that
   know better.
5. **Titles/actionbar.** Keep them viewer-local by default; add an opt-in
   policy for public titles if needed.
6. **Tests.** `p.playSound` to 20 players → 0 scene frames and 20 state frames
   (or 1 scene frame under a permissive policy); `world.playSound` → 1 scene
   frame; a private chat message → not public; a public broadcast → 1 frame.

**Open decisions**

- Default for private effects: `DROP` or `STATE`. Recommendation: `STATE` for
  recorded participants, because it preserves perspective information without
  polluting the scene; `DROP` for non-participants.
- Default for whisper chat: record as private/state or drop. Recommendation:
  record as private state only if the recipient is a participant; never as
  public.
- Whether public plugin broadcasts are detected by recipient count or only by
  an explicit API in v1. Recipient count is more automatic but heuristic;
  document the limits.

## Dependencies

- Case 012 (disposition engine) should land first; this case adds the
  publicity decision on top.
- Case 014 (region scope) affects which recipients count as "all".
- Case 016 (position/coverage) affects the range plausibility rule.
- Case 004 documents the chat default.

## Acceptance criteria

- [x] `player.playSound` to one or several players produces no scene frame.
- [x] `world.playSound` produces exactly one scene frame.
- [x] A chat message to a subset of the online players is not recorded.
- [x] A message to all online players is recorded once, with two or more
      players online.
- [x] With one player online, nothing counts as public chat.
- [x] The rule is documented and `includeChat` / `chatFilter` apply to every
      public chat form.
- [x] Tests cover hook-only sources, dropped ear copies and chat completeness
      at the bridge.

## Verification

- Automated: merger and bridge unit tests with fake hooks; chat policy tests
  with two recipient groups; a test for the one-tick window.
- Manual: a BedWars-like countdown (16 sounds per second), a staff chat
  message, a `/tellraw @a` announcement and a private kill sound; inspect the
  replay and the track contents.

## Effort

**M** – the merger/window logic and the chat policy are the substantial parts.

## Implementation status

**Implemented and verified, automated and with two real clients.**

A first implementation (draft PR 73) was reverted because it routed private
chat and private effects into recipient state tracks by default, bypassed the
chat policy for disguised chat, counted a single online player's message as
public, and added a second delivery layer next to `RecipientCopies`. The
implementation below replaces it.

**Root cause.** Publicity was inferred from receipt at a player connection.
`PacketDistribution.PLAYER_ONLY` covers packets the server hands as one
object around a position (sounds, level events, block events) and packets it
sends to listed players only (chat, plugin effects). At the connection both
look the same. The fix names where the scene event comes from instead of
inferring it from who received a copy.

**Decisions.**

- Private effects are dropped, not routed to state. Nothing replays sounds or
  chat from a state track, so a route would only store private data without a
  consumer.
- Without the server hook there are no hook-sourced effects; the recording
  runs and capture warns. The ear fallback is removed, because it records
  exactly the private sounds this case is about.
- With fewer than two players online nothing counts as public chat.
- Particles stay on the ear path; case 017 hooks the funnel that builds
  them. Explosions and global level events keep "receipt = public". Titles and
  action bars stay unrecorded.

**Changes.**

- `RecipientCopies` gains the kinds `sentByServer`, `sentByServerUnless` and
  `deliveredToAllPlayers`; its Javadoc and the `PLAYER_ONLY` Javadoc state the
  source of the scene event.
- Sounds, entity sounds, block events, block-breaking progress and local level
  events come from the hook only; copies at connections are dropped.
  `PaperCaptureBridge.publishSent` no longer wraps hook events as the copy of
  a pseudo recipient.
- `AllPlayersDelivery` (paper-common) records a chat message once, when every
  online player received it. The online set follows join, quit and the
  install seed.
- Player chat includes its chat type in the identity, so the two sides of a
  whisper never complete. Disguised chat is `configurable`, so `includeChat`
  and `chatFilter` now apply to it. System chat suppresses the action bar.
- Two defects the real-client acceptance found, both needed for chat and
  particles to be recorded at all: a connection learned its world only from
  packets seen while a recording was active, so a player who joined before
  the recording had none and every packet of that player was out of scope
  (it is now seeded on join and world change); and the eyes published the
  `PLAYER_ONLY` copies that a loop over all players also sends to them, so a
  broadcast was recorded once per eye on top of the ears (the eye path now
  leaves these packets to the ears and the hook).
- Removed: both `PublicChat` classes with their tests, the chat
  `suppressesRecipientState` privacy overrides, the `identicalPayload` and
  `keyedBy` declarations of hook-sourced definitions, and the ear fallback.
- Updated docs: `docs/capture-source-policy.md`, `docs/recording.md`,
  `docs/playback.md`, `docs/virtual-observer.md` and both adapter documents.

**Known limits.**

- A plugin that sends the same text to every online player one by one, or a
  group message while only that group is online, looks like a broadcast.
- A private `stop_sound` can still reach the recording.
- Particles are not yet separated (case 017).

### Automated verification

New or changed tests: `AllPlayersDeliveryTest`, `RecipientCopiesTest` (both
versions), the recipient-copy kinds in `ClientboundPacketDefinitionCatalogTest`,
the disguised-chat and system-chat definition tests (both versions) and
`PacketCoverageTest`. The adapter drift allowlist is updated for the changed
player-chat definition.

### Manual real-client acceptance

Temporary plugin under `build/tmp/acceptance-013/` (one command,
`/replayacceptance start`), Paper 26.3 with the server hook loaded, two real
clients `Voldechse` and `ABisslObdachlos` (participant), recording scope the
overworld plus a region. It was removed afterwards. Three rounds found the two
defects listed above; the last round passed.

| Recording | Replay ID | Verified track contents |
|---|---|---|
| Default policy | `cc366e24-6615-4869-bcbb-034087b8aa65` | World track: one sound (`world.playSound`), one level event (a block broken by a player, from the hook), two particle events (one public; one `player.spawnParticle`, still recorded until case 017). Global track: the public player chat once and the `Bukkit.broadcast` announcement once. Absent: both private `player.playSound` calls, the chat only the subject received, the private system message, the `/msg` whisper, the title and the action bar. |
| `includeChat(false)` | `1b2cd8c3-c4f5-4a61-b478-bdb9f0a18824` | The sound only; neither the chat nor the announcement. |

The one-player rule and the group-message limit are covered by unit and
bridge tests, not by a real-client run.
