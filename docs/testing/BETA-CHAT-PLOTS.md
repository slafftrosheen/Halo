# Interactive chat and provider selection

## How to try it

In Chat, open the three-dot menu and select **Chat provider**. Configured rows change the default for all chats and restore the last model through `ProviderControlRepository.useDefault` and `AiProviderRouter.selectProvider`. The Models button opens the Chat model browser filtered to that provider without changing selection. Unconfigured rows open setup. The picker groups on-device, local-network and cloud services. Selection alone does not establish a successful inference, authorize data disclosure, or change Private/Power mode.

Choose **Interactive plot** in that same menu to work offline. On an empty chat the suggestion with that label instead prepares a prompt for the selected model. Review the draft before sending it.

| Try | Expected behavior |
| --- | --- |
| Ask for a graph of a sine wave with adjustable amplitude | A committed function block opens with a movable cursor, zoom and parameter controls. Tap or drag across the line, or move the slider to inspect a value. |
| Ask for a chart of daily temperatures of −3, 0 and 5 degrees | A Markdown table with a label column and one to three numeric columns becomes a native chart. Select the measure when comparing multiple columns. Switch between bars and a line, inspect a point and disclose the original rows. |
| Open the plot editor and replace the return value with `Math.sqrt(x)` | Compile shows a gap for negative inputs. An unsupported call reports a character position. Reset restores the supplied code. Copy preserves an edited version outside the temporary preview. |

## Reply contract

`CognitiveTurnPreparer` supplies the same conditional guidance to fresh typed and final speech requests for charts, regardless of provider. The renderer accepts this format.

```halo-plot
function plot(x, a, b) {
  return a * Math.sin(x) + b;
}
```

The offline editor also includes a savings example. These optional header lines give the preview a domain, named sliders and an output label.

```halo-plot
// x 0 24 Months
// a 0 500 100 Monthly deposit
// b 0 1000 0 Starting balance
// y Total
function plot(x, a, b) { return a * x + b; }
```

The x header takes a minimum, maximum and label. Each parameter header takes a minimum, maximum, initial value and label. The y header names the result. All are optional and unique. Labels are limited to 36 characters. Bounds are finite decimal values between −1,000,000 and 1,000,000, with a span of at least 0.001. The slider starts within the range and supports 100 intervals.

The compiler accepts a single JavaScript function named `plot`, with arguments `x`, `x, a` or `x, a, b`. It compiles the returned arithmetic expression to a bounded list of stack instructions. Supported operations include decimal numbers, parentheses, unary minus, arithmetic operators (+, -, *, /), Math.PI and Math functions sin, cos, abs, sqrt, exp, log, min, max and pow. Parameters default to 1 with a range of −5 to 5. The graph samples 161 points per update. It is an approximation and may miss discontinuities between samples.

At most three closed plot blocks per committed reply qualify, each with a maximum of 1,024 UTF-16 code units, 128 instructions and 24 levels of expression parsing. A JavaScript fence beginning with `function plot(` also qualifies. Other languages, incomplete fences and excess blocks retain the normal code display. Non-finite results and magnitudes above 10¹⁰⁰ become missing samples. There is no host access, variable assignment, network call, loop, eval or general script execution. A separate [review console](B2-OFFLINE-COMMAND.md) runs Python and JavaScript only after explicit local confirmation in the debug beta.

## Ownership and persistence

- The committed answer remains the source for inspection, save, reopen and readback. Local edits and cursor movement never mutate chat history. Android can restore viewport controls. Reopening the saved chat reconstructs its plots from the original message. A preview is not a tool receipt.
- These are presentation controls. No new model-callable host action or approval route is introduced. Existing checklist and quiz progress uses the [versioned saved-chat operations](B2-CHAT-CARD-INTERACTIONS.md). Existing script review and export remain separate from visual previews.
- Provider discovery and checks use the existing `halo.provider.configuration` skill. Changing the account used for future requests remains a user choice. No picker action transmits a prompt or credentials to a model.
- The plot, terminal and code icons were processed as two editable shape layers in Picsart and converted from the resulting Bézier geometry to Android vector drawables. No runtime asset fetch is needed.

## Acceptance

The compiler and card tests cover syntax limits, unsupported calls, precedence, numeric gaps, incomplete fences, bounded chart projections and multilingual requests. Compose tests exercise switching chart types, editing, errors, message isolation and provider setup versus selection.

### Beta validation, 2026-12-21

The debug build of 1.0-beta.1 (3) used source commit `87771884894ff5eb99f068fbe6959fe4852bbe7a`. The two local Android Studio settings files were excluded from source control changes. The packaged APK and the installed base APK had the same SHA-256 digest, `2905766b11e75af8839118a88c51869698a025f48098cb80ccb250a5a59465e3`. A physical Android API 37 phone completed a cold start and displayed the welcome screen. No onboarding choices or provider credentials were supplied during verification.

The focused Gradle run passed all 93 tests, with 49 app tests, 30 AI router tests and 14 cognition tests. The narrow plot render was inspected at 328 dp. `HostFirstSkillAuditTest` reported 51 enabled skills, 399 registered tools and zero orphaned, unresolved, duplicate or permission-mismatched entries. Registration alone does not establish that each operation works on the phone.

| Workflow | Automated evidence | Device acceptance remaining |
| --- | --- | --- |
| Choose a chat model | Setup, model browser callback, selection failure and router tests | Exercise configured local and authorized cloud models, then check selection after restart |
| Inspect a chart in a saved answer | Committed reply gating, chart type, signed values, table disclosure and answer isolation | Generate answers using typed and spoken requests on both routes and reopen after process death |
| Adjust a calculator and edit its expression | Named inputs, recalculated totals, zoom precision, invalid code and reset boundaries | Check phone interaction, real provider formatting and copy behavior |

The existing `halo.provider.configuration` skill exposes `halo_provider_catalog`, `halo_provider_state`, `halo_provider_refresh_models` and `halo_provider_test_connection`. It cannot approve a provider switch. The saved-chat operations `halo_chat_answer_cards` and `halo_chat_answer_select` retain their existing scope. Plot cursor and editor changes are local gestures with no new registry operation, durable outcome or replay. Voice recognition and live provider acceptance remain open.
