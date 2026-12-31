# From drawing to document

This guide describes the editor changes in source. The [verification record](../testing/HALO-EDITOR-WORKSPACES.md#creative-editor-acceptance) lists the checks that still need a phone.

## Draw in layers

1. Open a drawing in **Studio**. In **Layers**, choose a drawing or image. A lock on its group also protects the layer. The eye controls visibility. A hidden layer remains part of the project.
2. Open **Layer groups**, choose adjacent layers and name the group. Preview the change. Use **Move together** to shift the contents, **Stack order** to move the group, or **Ungroup** to leave the artwork in place.
3. For a texture inside a silhouette, place the texture above the silhouette. Choose **Clipping mask** and check the base name. **Clip to layer below** uses the base's painted area. Hiding that base hides the clipped layers too. **Release clipping** restores the whole layer.
4. To fit artwork to a surface, open **Perspective**. Drag the corners or edit their values. Keep all four corners in clockwise order. A crossed or collapsed quadrilateral cannot be applied. **Reset** returns the corners to their original rectangle. Compare the preview before applying.

A change to the project during review invalidates the preview. Reopen the current layer and inspect it again. When a drawing cannot be saved, keep the drawing open and try **Save as**. **Discard strokes** abandons the unsaved work.

## Animate a drawing

Use **Frame animation** on one visible layer or a group of consecutive layers. Choose the active drawing, add a blank frame or duplicate an existing one. Release any clipping on that group first. Layers outside the sequence stay in the picture.

- **Onion skin** shows neighboring drawings while you edit. It stays out of playback and exported pixels.
- Set the speed from 1 to 24 frames per second. Each drawing lasts 1–48 ticks. At 8 fps, holding for 4 ticks shows it for half a second.
- Scrub or play the sequence, check the timing and choose **Apply timeline**. Timeline undo and redo affect the staged sequence. After applying, the project records the sequence as a single edit.
- Use the previous and next frame controls while drawing. Halo waits for pending strokes before changing sheets. Use the timeline to select a locked or image-based frame.
- **Show layers together** ends the animation view. Use **APNG** for a loop, **HALO** to continue editing, or a still format for the current picture.

## Choose a Studio file

Open **Export a copy**. Pick a format and check the size and preview. Review the saved file in Halo before sending it anywhere. Some choices are disabled for projects they cannot represent.

| Choice | What the copy preserves |
| --- | --- |
| PNG or JPEG | PNG supports transparency. JPEG uses a flat background. Both capture the current picture. |
| PDF | A PDF drawing of supported vector and text content. Linked images, perspective, clipping and certain transforms need a different format. |
| Image PDF | A rendered page at the selected resolution. It cannot restore original text or layers. |
| HALO | Editable drawing, groups, frames, effects, and source image planes when approved. A complete image can include areas behind a mask or crop. |
| OpenRaster (ORA) or PSD | Named raster layers with supported visibility, opacity, grouping and clipping. Text, vectors and perspective are painted into the individual layers. An active animation becomes a layer stack with the current exposure visible. |
| SVG or DXF | Supported vector shapes. Check the target program's units, fills and strokes. |
| APNG | A transparent, looping sequence with per-frame timing. Reopening creates image frames. Use HALO to keep the original drawing tools and layers. |

**Before sharing** check what else the file contains. A layered copy can contain hidden artwork. A HALO package can contain full source imagery. Each needs its own acknowledgement when present. For a copy containing only the reviewed visible result, use PNG or Image PDF.

Open a supported HALO, ORA, PSD or APNG from the file tools or Studio. Check the cover, frame or layer count and hidden content. Opening it as a new project leaves the saved file in place. The archive import is bounded to 20 MB. Projects allow up to 32 layers and 65,536 ink points. Layered exchange has a 16 million pixel budget across planes. APNG has a 48 million pixel budget across frames and requires 2–32 frames, infinite looping and delays representable on Halo's timeline. Unsupported formats or oversized projects require a different source.

PSD exchange targets 8-bit RGB paint layers and one level of groups. It does not reconstruct adjustment layers, smart objects, arbitrary masks or nested folders. ORA exchange handles normal PNG stacks, a single group level and supported isolated clipping runs. Keep the original file when moving between editors. Third-party compatibility still needs independent samples.

## Take artwork to Canvas

From a saved output choose **Insert into Canvas**. Select an existing board or give a new board a title. Check the file preview and confirm once. This places a file reference. Editing the original drawing later leaves the saved copy unchanged. Someone opening a layered file can see its hidden contents.

For a poster that follows project edits, use a linked Studio poster frame instead. A print review uses a specific poster revision. If its project or sources change, prepare a new preview. See [page order, selecting PDF pages and printing](CANVAS-DAILY-FLOW.md#set-a-page-then-rehearse).

## Reorganize a long note

From the outline choose **Organize sections**. Pick a heading and inspect the section's extent. Move it earlier or later among siblings, nest it under its preceding sibling, promote it or duplicate it. Child sections and paragraphs travel with the heading. Compare the outlines before applying. A conflicting review or a heading that cannot change levels keeps the action unavailable.

## Move a table between Notes and Sheets

1. In Notes choose **Table**. Paste CSV, tab-separated rows or a Markdown table. Check the header and the parsed cells. Use **Cells**, **Rows**, **Columns** or **Size** to work on one task at a time. Tab and Enter advance through the grid.
2. To sort, select a column and choose **Ascending** or **Descending**. The header stays put. Empty values come last. For a transposed table, check which former column becomes the header. Compare with the saved table and apply the draft.
3. After saving the note, choose **Copy table to Sheets or CSV**. Review any literal prefixes used to keep formula-like values from executing. Create an editable sheet or save a CSV file. The note stays intact.
4. In Sheets, select a range and choose **Range to Notes**. Inspect the skipped rows. Set **First row as header**, then choose **Values** or **Formula text** when formulas exist. Tap a preview cell to see its source address. **Create note** makes an independent editable table.

A table has at most 20 columns, 50 data rows, 500 characters per cell and 12,000 characters in the encoded paragraph. Cells contain single-line text. Split a larger table or use Sheets. A table saved in Notes keeps its Markdown representation. PDF output repeats headers where possible and uses labeled cells when a grid will not fit. EPUB retains table structure.

## Match captions to a video cut

Open a local video in the file tools. Set the cut range and open **Edit captions**. Load a supported SRT or WebVTT track, paste timed text, or add a line at the playhead. Seek to each line to correct the words or timing. Split at the cursor and playhead, join adjacent lines or shift the track. Time inputs accept milliseconds or clock times such as `01:03.250`.

Review the lines outside the interval and the lines crossing a cut. Including a crossing line clips it to the retained time. The saved track starts at the cut's time origin. For example, a cue from 200 to 1,100 ms on a cut starting at 500 ms becomes 0–600 ms if retained. **Save captions** creates a separate SRT or WebVTT file. Saving a video cut and saving its captions are distinct operations. A subtitle export does not re-encode video.

## Ask Halo

The following requests identify an editing task. Halo still needs the correct project, board, note or file, the current revision and any required approval.

- “Show page 2 on the selected Canvas card.”
- “Transpose the table in my note Inventory.”
- “Copy rows from Sheets into a note.”
- “Export Studio project Cover as PSD.”
- “Shift captions by 250 milliseconds in the video Interview.”

If a write is interrupted, inspect the saved item before trying again. A request to review or open something gives no proof of a saved change.
