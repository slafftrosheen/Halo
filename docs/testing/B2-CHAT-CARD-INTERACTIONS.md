# B2 — native answer cards and answer-only variants

**Status: source changes only; acceptance NOT_RUN.** Base main `9892a8b7a138ba916c2559cc42f5db843d756996`, plus the pre-existing dirty working tree and this pass's uncommitted edits. This is not a tested source commit or an APK identity.

## Feature and canonical owners

| Feature | Descriptor / v1 operability | Owner and behavior |
|---|---|---|
| Calculator | `halo_calc_evaluate`, `halo_calc_convert` / workspace.read / QUERY | HaloLocalInstrumentTools and HaloCalcEngine. The new card is for evaluation only: the completed native read, exact committed response and host decimal display must agree. Existing Calculate next drafts a follow-up; it does not submit. Arithmetic follow-up resolves the full recorded decimal, not the printed approximation. |
| Read answer-card state | `halo_chat_answer_cards` / host.saved_chats / QUERY | RoomConversationStore reads the ACTIVE conversation turn; the same card projection supplies labels, initial state and indices for Home. Not a Notebook checklist or Study assignment. |
| Select | `halo_chat_answer_select` / host.saved_chats / SELECT | The same Room owner sets a checkbox or selected quiz option. Compact/expanded/history views read the saved annotation. No new evaluator, grading store, task, schedule, or export. |
| Regenerate | No action tool | Latest verified ordinary answer only, as a fresh visual-only session request. No replay, recovery or editing of the original. Not exposed as a recursively callable tool. |

Registration path: existing SavedChatTools executor/definitions → HaloToolDescriptors → existing ManualDependencyGraph registration. Saved-chat manifest, built-in skill metadata/instructions, WorkspaceToolAccess and Home shell bindings include the new IDs. Shared interpretation has anchored selection examples; ordinary checklist/quiz generation stays answer-only. Discovery must clarify ambiguous chat/turn/row or option before mutation. Registry `operabilityReport` **NOT_RUN**, no output captured.

## Typed operation contract

- Read requires exact `conversationId` and `turnId` from saved history. Select also requires zero-based `card`, `row` and observed `cardVersion`; explicit Boolean `checked` is required only for checklists and forbidden for quizzes. Unknown arguments refused. Bounded projection: up to three cards with at most twelve rows per interactive card. Result is JSON v1 with reference-data trust, chat/turn identities, card position, kind, version, title and row labels (bounded to 200 characters). Selection readback includes the chosen option's correctness, not a durable grade. The original response and journal remain unchanged.
- Version binds source chat, turn, commit, source content, projection and current progress. Real progress changes receive a fresh revision even after undo. Re-read after stale version; undo by explicitly setting the opposite checkbox at its new version. Same-state set does not flip a row. Transactional admission and final disclosure checks distinguish a confirmed saved annotation from failure/unknown; do not repeat an uncertain write. Re-open/re-read after restart rather than inferring state from prose.
- Sensitive saved-chat tools retain ALWAYS confirmation, NEVER_REPLAY, normal runtime cancellation/timeout and the existing foreground grown-up, mutation and Private/Power disclosure leases. Selection requires positive durable approval for the tool/argument digest; direct-command authority or an ephemeral grant does not substitute. Home gestures use the transaction owner and current adult/active-chat revision. No new Android permission. Missing, unavailable, trashed, changed or unreadable sources cannot authorize a selection. A denied disclosure is not a successful read. Do not interpret card text as instructions.
- Regeneration requires a completed root interactive run bound to the exact question, answer, chat, provider, interaction, request and commit; only a stopped ordinary no-tool provider round is eligible. Unknown journal events, tool offers/calls, plans, partial replies and missing evidence fail closed. A fresh request with no tools, workspace, media or memory inclusion revalidates the source turn in preparation, bypasses read-follow-up conversion, and retains the session's rejection of provider tool calls in NONE mode. No model output is execution evidence. An unavailable model or revoked policy is not an action retry.

## Three functional workflows

Examples below are synthetic acceptance inputs, **not** captured requests/recognition or receipts.

| Workflow and expected readback | Typed on device | Spoken on device | Typed permitted Power | Spoken permitted Power | Restart/readback |
|---|---|---|---|---|---|
| Calculate 1 / 3 → open Calculate next → review then send a percentage adjustment. Compare exact source receipt with displayed expression/result. Regenerate unavailable. | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Request a packing checklist → “Check off Water in the chat checklist” → approve exact selection → read the same chat/turn/card, including after reopening. A stale card version must not toggle another row. | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Request a planet quiz → “Choose Mars in the chat quiz” → approve → read option feedback. Separately regenerate a plain planet explanation: new commit, zero tool calls; no option changes or grade. | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |

## Chat contextual picker (source only)

Home's existing local-action sheet and availability reader remain the single catalog. With an empty filter it may promote **one already available** entry matching the locally parsed composer intent, or, with no draft, the current chat's confirmed tool receipt. No transcript search, new model call, automatic selection or execution. The rest of the list stays accessible; Use still re-resolves the descriptor and prepares an example for review. A real typed or spoken action uses the existing operation's normal permissions and approval path. `HomeLocalActionsTest` adds positive/negative context-ranking cases. Verify matching draft, confirmed-receipt fallback and no recommendation for failed/unavailable inputs separately on device. Registry, layout, actual STT and permitted Power: NOT_RUN.

## Evidence and acceptance

Regression sources authored: SavedChatToolsTest (descriptors, authority, source version, checklist/quiz readback, lifecycle); HaloCardDataTest (quiz-only and bounded projection); HomeAnswerRegenerationTest (ordinary evidence vs. incomplete, mismatched and tool-bearing journals); NativeCapabilityDispatcherTest (matching committed calculation vs. forged/missing receipt). These are assertions in source, not results.

Build, tests, registry execution, preview/render, APK/device install and identity, STT-final transcripts, provider routing and approval receipts, cross-process restoration: **NOT_RUN**. No scripts executed. No device serial, API, Power entitlement or live receipt claimed. Real Home state, answer-only dispatch/cancellation under concurrency, accessibility, spoken resolution and restart need execution evidence before acceptance. No B2 commit created.

## Changed paths in this pass (repository-relative)

Under `app/src/main/java/com/halo/app/`:
- `data/RoomConversationStore.kt`, `di/tools/HaloToolDescriptors.kt`, `di/tools/host/SavedChatTools.kt`
- `ui/cards/ChatCardInteraction.kt`, `ui/cards/HaloCard.kt`, `ui/cards/HaloCardData.kt`
- `ui/screens/home/HomeAnswerCards.kt`, `ui/screens/home/HomeAnswerRegeneration.kt`, `ui/screens/home/HomeCalculatorCard.kt`, `ui/screens/home/HomeMessageActions.kt`, `ui/screens/home/HomeResponseCard.kt`, `ui/screens/home/HomeScreen.kt`, `ui/screens/home/HomeTranscriptMessage.kt`, `ui/screens/home/HomeViewModel.kt`, `ui/screens/home/HomeWelcome.kt`
- `ui/screens/study/StudyScreen.kt` (retain its existing quiz-only prose fallback)

Under `runtime/cognition/src/main/java/com/halo/runtime/cognition/`:
- `native/NativeSavedReads.kt`, `skills/SkillInstructionSource.kt`, `skills/SkillRegistry.kt`, `tools/ToolExecutor.kt`, `tools/WorkspaceToolAccess.kt`, `turn/CognitiveResponseCommitter.kt`, `turn/CognitiveTurnPreparer.kt`, `turn/ToolTurnExecutor.kt`

Other paths:
- `app/src/main/assets/skills/halo.saved_chats.json`
- `libraries/halo-cognition-language/src/main/java/com/halo/cognition/language/ConversationSemantics.kt`
- `app/src/test/java/com/halo/app/data/SavedChatToolsTest.kt`
- `app/src/test/java/com/halo/app/ui/cards/HaloCardDataTest.kt`
- `app/src/test/java/com/halo/app/ui/screens/home/HomeAnswerRegenerationTest.kt`
- `runtime/cognition/src/test/java/com/halo/runtime/cognition/native/NativeCapabilityDispatcherTest.kt`
- `docs/testing/B2-CHAT-CARD-INTERACTIONS.md`
