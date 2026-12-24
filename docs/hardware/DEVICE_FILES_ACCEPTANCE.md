# Device files — local acceptance for #66

Implementation: [batch 004](../engineering/HALO-DEVICES-066-EXPANSION-004.md). No hardware results are recorded yet.

## COLMI A2 / existing HeyCyan adapter

Use your exact saved A2, connected through its existing verified profile and READY. Names alone do not establish protocol compatibility.

1. Record one photo, a short video and a voice recording on the glasses. Open Devices → A2 → Files on glasses → Browse. Approve the Android Wi-Fi request if shown. Confirm all manifest categories/names; browsing must not silently import or capture anything.
2. Select a photo and video, Copy selected to Library. Observe byte/item progress. Open each saved result via Continue in Halo. For photos, exercise available Studio/Chat/Study destinations with explicit privacy policy. For videos, open using a compatible Android viewer. Compare exported bytes/checksum; do not treat filename or container MIME as playback evidence.
3. Import the voice recording. If its bytes have a recognized container, exercise the compatible local playback/Canvas path. A raw proprietary recording must remain an original file with a format warning; do not claim transcription/codec support from successful transfer alone.
4. Import the same files again and restart Halo. Confirm one canonical file per device+remote ID+digest. Rename/edit the Library title, Trash it, repeat import: no duplicate or implicit restore. Restore from Library and read the same bytes. Delete/replace the source file on the glasses using its own supported UI: only an explicit fresh browse/import may discover changed bytes.
5. Export a 24–100 MiB imported video from its Library file details. Pick a destination. Confirm VERIFIED only after actual destination readback; compare SHA-256 using an independent local tool. Deny the picker, remove read permission, or disconnect destination storage: retain cancelled/failed/unknown outcomes, never report an exported copy or replay a write automatically.
6. Cancel during the second file of a multi-file import. First committed file remains; partial file is absent. Cancelled status comes after cleanup. Toggle Bluetooth/Wi-Fi, turn off the glasses, switch selected device, background/lock Halo and force-stop during transfer. After restart there must be no automatic download/reconnect caused by the lost operation; completed Library files remain and the next explicit operation starts cleanly.
7. Check insufficient phone storage, unknown size, >256 MiB, a changed manifest and a failure during mode restoration. Preserve existing Library files. No guessed device-delete/reset command may be sent. Local Library Trash affects only the copy.
8. Repeat catalog/import/stop via typed then genuinely spoken requests. Capture resolved tool IDs, opaque versions, phases and saved object IDs without storing private media/credentials in Git. Power metadata needs existing sharing approval; export prepare/status tools intentionally reject the remote route.

## Native photo adapters

For an adapter whose `aiPhotoAvailable` is actually true, capture one image into shared review, Save, reopen its Library/Notebook object and use existing attachment actions. Discard an unsaved capture and verify it disappears; discard a saved review and verify the Library object remains. Try an old captureId/assetId after a new capture: it must reject. The [Frame photo](BRILLIANT_FRAME_STATUS_ADAPTER.md) confirmation is a separate manual preview. It does not expose a generic camera or album transport.

Verify EyeVue T (JSON), SK and Direct (XML) and TuneBuds (E7) individually. Confirm the network prompt and selected interface, compare names, sizes and checksums, and verify that leaving the screen without a background grant closes the session. Test refresh, a changed selection, a failed download, retry, disconnect and two-minute idle cleanup. Android file adapters exist for these families. Full album and radio behavior still require physical acceptance.

XREAL xbx a01+ remains a display endpoint and Huion Inspiroy 2 remains a pen-input endpoint; no device filesystem is inferred for either.

Record APK/commit, Android API, exact device/firmware, sample format and size, expected/actual SHA-256, and pass/fail for each action. Keep #66 open until real-device and voice/provider evidence exists.

## Automatic session acceptance

After a successful browse, compare the [Auto-sync](../protocols/heycyan/LIVE-AND-SYNC.md) review with the full manifest. Test new-only and include-existing separately. Start a photo-only session and switch to another app. Confirm that existing files, audio and video remain excluded and one new stable photo appears once. Verify the Library content digest. Some firmware may not allow shooting while transferring. Record that limitation and whether the HTTP endpoint remains open after the first download.

Choose a 10 MiB per-file limit with an 11 MiB video and a small photo. Verify the known oversize entry is skipped before download and the photo can still use the first slot. Repeat with unknown length. Verify the first report of an excessive size or downloaded byte count prevents import. Close the native connection and check the last session totals against Library, including duplicates, trash and failures. Reopening an unrelated device must never show that receipt.

Choose one file with new photos only, then introduce two new entries. Only one should be attempted. Choose four and pause from the notification during the first copy. Verify that this file completes and no next save begins. Remove a candidate from the glasses and resume. Confirm a fresh listing before another download. Check the duration selection and countdown against elapsed time, including paused time. Let a five-minute session expire. Cancel from the notification in a new session, then repeat with low charge, lock, network loss and a replacement connection. Check cleanup and the remaining saved files. Use a changed manifest and more than 16 candidates for limit and replay tests. No automatic reconnect should occur. Real glasses results for this extension are NOT_RUN.

## Reviewed original and quiet stop

- Start from one fresh EyeVue or TuneBuds listing. Select one supported JPEG and choose review. Compare size, digest and dimensions with the source. Finish or discard the temporary capture before the next request. Verify a changed listing, disconnected pair, active transfer, invalid digest or locked device cannot replace the current review. Repeat with the separate HeyCyan owner. No native file command is inferred for Frame.
- On a single authorized connection, choose new photos, four or more files, and stop after four quiet checks. Leave the camera idle for more than a minute before taking anything. The session should still be armed within its selected time limit. After the first transfer, introduce a second photo while the quiet counter reads three. Let the listing stabilize. A video alone should not reset a photos-only watch. Confirm four subsequent unchanged polls end the grant and the device shows the reason.
- Repeat with quiet stop off, pause during an active transfer and expire the session. A pause must never extend the approved time. Verify notification cleanup and Library receipt counts. Physical results for these cases remain NOT_RUN.
