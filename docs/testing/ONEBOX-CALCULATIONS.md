# Halo cross-app calculations and study checks

Source revision ea7e39ecebbbc9b7101d5433e20cb0ef6b197a99. Android API 35, HaloBeta35, emulator-5574. These are local calculations. Live voice and cloud acceptance remain open.

## Operations

The calculation forms and InlineReviewTools call scenarioResult in ScenarioMath.kt. The separate keyboard query and the playable keys share keyPitch. ToolOperability v1 declares halo.inline.review, QUERY, TEXT and VOICE_FINAL. CrossAppTest registered the host definitions through HaloToolDescriptors.assistant. The registry returned an empty operabilityReport for the inline feature binding.

| Tool | Required string fields | Example used for both dispatcher sources |
| --- | --- | --- |
| halo_split_bill | amount, currency, people, tipPercent | Split 23 EUR between 3 people |
| halo_loan_estimate | principal, currency, annualPercent, months, extra | Loan 1200 EUR at 3 percent for 12 months |
| halo_date_span | start, end, includeEnd | Weekdays between 2027-01-01 and 2027-02-01 |
| halo_milestone | eventDate, asOf | Anniversary 2024-02-29 as of 2027-01-01 |
| halo_element | element | Element iron |
| halo_dice_odds | dice, sides, target | Odds of 7 with 2d6 |
| halo_reading_time | words, wpm | Read 600 words at 120 wpm |
| halo_screen_color | hex | Screen color warm |

ScenarioRequest only handles explicit matches. Missing details can be supplied in the form. Fields accept 1–18 literal characters. The owner validates currency precision, up to 99 shares, up to 600 loan months and up to 3660 days. Loan interest uses the nominal annual rate divided by 12 without fees. Weekdays exclude weekends and include public holidays that fall on a weekday.

The closed scenario JSON result contains summary, seed, rows and values. CONFIRMED refers to the calculation alone. Native dispatch checks the seed and the card checks the recomputed summary. A model fence can supply editable values. It cannot grant permissions or request a write. No file, account, calendar, previous message or active scan is read by the query. There are no source revisions or durable query IDs. Recalculating explicit inputs has no external effects. Reset restores the card inputs.

The host requires foreground adult access, a local target and a valid pause and profile check before and after calculation. Invalid arguments are rejected. Cancellation propagates through the existing runtime. Creating a sheet and opening a note for review are separate user actions. No save or export is automatically replayed.

The separate halo_piano_note tool takes one text key from C2 to B6, with optional sharp where applicable. It returns key and hz. Its catalog and owner were tested separately from natural language dispatch. Touch playback starts muted and has no model-controlled play operation. A cue sheet accepts a word count and rate. A script, marquee, mirror, manual dice rolls and a solid color display require explicit UI actions. A color patch cannot establish the state of a physical panel.

Parcels use the local ITEM log with a Parcel prefix. The existing halo_daily_list, halo_item_add, halo_item_move and halo_item_undo_move operations retain saved row IDs, version guards and approval rules. Source replay tests cover encode, decode and undo. No live tracking. A random tool suggestion uses available routes only. It never grants access. The article copy has a destination picker, profile checks and source-version and content-revision checks before writing. There is no model permission to select a document provider. Live file-provider failure recovery and cloud readback remain NOT_RUN.

## Verification

The dispatcher regression used a test executor for both USER and MICROPHONE with the examples above. The real owner was tested separately. The table distinguishes verified local UI and execution from end-to-end assistant requests.

| Workflow | Local evidence on API 35 | Typed chat | Live speech | Power typed or spoken | Durable readback |
| --- | --- | --- | --- | --- | --- |
| Bill | 320 dp card changed from four shares at EUR 23.10 to three at EUR 30.80 and reset | NOT_RUN | NOT_RUN | NOT_RUN | After force-stop, reopened Split a bill in Sheets. A2:C3 held 1 and 2, each 42.00 EUR for an EUR 84 total. |
| Loan | 320 dp at 1.4× font scale. Matching receipt showed EUR 369.71, mismatch hidden. Selected the balance chart and verified month 1 at 9671.96. | NOT_RUN | NOT_RUN | NOT_RUN | No save requested |
| Dates | Local host returned four weekdays from 2024-02-28 through 2024-03-04 inclusive. Nonlocal target rejected. | NOT_RUN | NOT_RUN | NOT_RUN | No save requested |

Additional checks exercise the 118 element positions and lookups, 8d20 outcome bounds, 29 February recurrence, cue segmentation, parcel history, frequency lookup and narrow layouts. The final gate followed fixes to the dispatcher test fixture, the keyboard skill binding and a Kotlin bytecode issue in the composable. The combined run passed 458 selected host tests. The final keyboard opened silently at A4 and changed to D4. The element picker, dice history, practice controls and solid color disclosure ran on the emulator. Audible playback and live hardware remain unverified. The first instrumentation run passed 25 of 26. The large-font test missed the switch in a nested horizontal strip twice. Scrolling the outer container brought it into view. A separate touch check through Sheets verified the plotted balance and exposed an inappropriate sum of monthly balances. The final regression checks that the column retains its maximum and omits the sum. All 30 Android checks passed on the final run including synthetic glasses inputs. No physical glasses, live STT or cloud generation were tested. The Xiaomi received the earlier D85559193EDE build with installed hash and launcher verified. It disconnected before this expanded build. The emulator used a disposable overlay. Render checks used Compose semantics and the Android UI hierarchy.

- App SHA-256 `47A018BDCC361DB91CEB77354A740F54D6C7BEC4A5C230325F18BECE4D708DD4`
- Android test SHA-256 `22E5C752339AFC43B436A3AD1B6D3FD26BE10CA7523DEB27A01A3C75BF4DCBA5`
