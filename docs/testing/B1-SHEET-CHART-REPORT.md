# B1 — source-bound Sheet chart and editable Notebook report

Historical baseline: the later [B1/B3 report and handoff record](B1-B3-REPORT-HANDOFF.md) supersedes the paragraph-only report, arguments, storage identity and follow-up limitations below. Neither record is a passing run.

Status: sources authored, **not acceptance evidence**. Based on working tree over `9892a8b` (not a tested commit). No build, test, preview, device or provider run authorized in this pass.

## Feature and canonical owners

The existing Sheets chart panel displays one selected column against absolute row numbers. Range review and the visible-row filter determine the exact selection; a header row is excluded when headers are enabled. Bar and line use the same points. Save report is an explicit action, not an effect of opening a chart. The shared data projection is `sheetChartData`; `WorkspaceSheetReports` resolves the active CSV via `WorkspaceTextDocuments`, creates through `NotebookRepository` and commits editable paragraph blocks through `NotebookDocumentRepository`. No automatic export, image generation or sharing. In Chat, HomeScreen exposes Review sheet report on the live committed response and the original history row. HomeSheetReportEvidence joins the stored turn to a completed root run and its response commit; it requires a single pre-commit Sheets invocation/outcome with matching call, invocation, argument digest and complete typed payload. Generic answer cards, model text, latest activity and transient replies cannot supply this action. Missing, ambiguous or truncated data has no actionable review.

| Registered file action | v1 capability / operation | Example intent |
|---|---|---|
| `halo_sheets_chart` | workspace.read / QUERY | “Chart B2 and B4 of Budget.” |
| `halo_sheets_save_report` | workspace.write / CREATE | “Save those two rows as a bar chart report in Notebook.” |
| `halo_sheets_report_status` | workspace.read / QUERY | “Did the report for that selection save?” |

Registration sources: `FileToolExecutor` delegates to `WorkspaceFileEditingActions`; file descriptors, built-in Files skill and asset, workspace-content classification and Sheets shell bindings name the actions. Review output from `registry.operabilityReport(featureBindings)`: **NOT_RUN**; assertion authored in `WorkspaceSheetReportsTest`. Both typed and STT-final channels use the existing runtime registry. There is no new hardware operation or separate voice execution path. Ordinary Notebook reading/editing/lifecycle remain with their existing tools. Ask for the exact source, column, row set or requested style if unclear. Never construct a source from card prose.

## Typed operation contract

- Closed arguments: `noteId`, observed integer `revision`, zero-based `column`, strictly increasing `rows` (1–40 absolute indices). Saves and status also require `chartKind` (`BAR` or `LINE`). No supplied cells, chart values, file path or URI. No hidden prefix selection when over the cap.
- Preview and save read the active CSV at that revision under Room transaction. Local numeric display values use the existing limited grid evaluator and decimal reader. Non-numeric cells have no point; the selection still includes their row IDs. Empty numeric selections cannot save. Stale, archived, missing, wrong-format and out-of-bounds sources are not replaced by a different source.
- Results are bounded JSON. Preview returns exact selection and `{row,value}` points (decimal strings). Save returns `reportId`, `reportRevision`, `source`, `chartKind`, `created`; confirmed only on return from the transaction. Provenance records the created revision, chart data and selection with the source note ID/revision. Later edits to the report do not rewrite its creation provenance. These are editable chart **data**, not an exported or embedded PNG/PDF/workbook.
- One report per source ID/revision/column/ordered rows/style while provenance exists. A second explicit save returns the active report rather than replacing edits. On uncertain outcome, **query status**, do not repeat the write. Status uses the original identity without demanding that the sheet is still at that revision; reports current report ID/revision, `NO_RECEIPT`, or `UNAVAILABLE`. Purge can remove evidence; no receipt is not proof a write never happened. Inactive/inaccessible sources do not confer lookup authority. User can edit or trash the report with Notebook's existing controls.
- File descriptor policy: save is reversible, user-policy confirmation, `NEVER_REPLAY`; preview/status are reads. Existing execution timeout/cancellation, workspace content categories, capability/Kids and Private/Power approval gates are not replaced by UI state or model text. The file executor checks host object-policy access for the route. Created reports get explicit local-only access (excluded sources stay excluded); no external Android permission requested. UI uses the existing busy/pending operation owner, which does not restart an interrupted write.

## Chat review and Notebook handoff (source inspection)

“Chart B2 and B4 of Budget” selects SHEET_ANALYSIS in the shared language layer. The grounded plan searches Notebook and offers exact CSV revision read, chart and status queries, not a save. A permitted provider must resolve the actual sheet and call the tool; this is not a deterministic voice chart generator. The review shows absolute selected cells, numeric points and bar/line choice. A separate tap requests one registered save through SkillExecutionService; a status tap is read-only. Pending approval, rejection and missing receipts are not saves. A verified report ID and current revision open the existing Notebook note editor; neither opening the editor nor querying status is an export. Export there explicitly creates a TXT/Markdown copy, or a paginated note PDF through its separate review. No chart image, workbook, external delivery or in-place revision of the source CSV is implemented. No deictic voice command to press these Chat buttons is claimed.

## Three functional workflows

These are requested checks, not results. Use the same semantic request by text and actual speech. Record the resolved descriptor, policy/confirmation result and exact IDs/revisions without retaining private contents.

| Workflow | Typed on device | Spoken on device | Typed permitted Power | Spoken permitted Power | Restart/readback |
|---|---|---|---|---|---|
| Select/plot B2 and B4, exclude filtered B3; compare decimal values and row IDs | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Save a bar report, edit its first paragraph, locate original receipt without replacing edits | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Change source revision, reject stale save, reconcile edited report; explicitly export current report revision and inspect separate file/provenance | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |

## Evidence and gaps

- Authored `app/src/test/java/com/halo/app/data/workspace/WorkspaceSheetReportsTest.kt` against the existing isolated Room/Robolectric fixture. Cases cover sparse absolute rows, numeric formula display, invalid selection, denied access, stale/inactive source, editability, provenance, duplicate suppression, status, no new files and registered-feature metadata. An in-memory database fixture is not process-restart evidence.
- Focused compilation, regression results, registry review output, APK/source identity for a build, render/accessibility inspection, installed APK/device serial/API, recognition, Kids/Private/Power policy acceptance, provider and restart readback: **NOT_RUN**. Keep B1 open until verified. Chat integration is source-reviewed only. HomeSheetReportEvidenceTest covers identity, sparse points, misleading prose, duplicate/late outcomes and malformed or uncertain receipts; HaloRequestsTest adds chart routing; WorkspaceSheetReportsTest includes denied/stale export and explicit revised TXT copy/provenance. No claim of desktop execution, actual spoken resolution, approval continuation, device display or provider acceptance.
