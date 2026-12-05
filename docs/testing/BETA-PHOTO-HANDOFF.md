# Phone photo handoff verification

The Android camera and capture store own the file. The native request owner matches the camera result to the conversation and exact interaction. Chat reads the state of that request and opens the saved Notebook item only when it has its exact ID. A later camera request supersedes the older result for follow-up questions.

| Workflow | Canonical operation and evidence |
|---|---|
| Ask halo to take a photo and return before it is saved | `halo_native_destination` with `destination=photo_capture` dispatches the Android camera after the existing approval. The originating reply stays in the camera-waiting state. |
| Finish taking the photo and open it | The capture store commits the image to Inbox. The original chat shows the saved status and opens the exact item. Other chats have no matching photo receipt. |
| Keep talking, reopen the chat, or restart Halo | The original turn keeps its photo card. Its link requires an active local note and owned image attachment for the exact journaled request. Trashing the note or removing the image removes the link. |
| Ask whether the photo saved | Typing or speaking “Did my photo save?” resolves `halo_native_result` with `latestPhoto=true` through the same native dispatcher. This read uses the run’s bound conversation and can run locally without an inference model. |
| Cancel, stop, expire, or switch conversation | Cancelling before the import reports that the camera session ended without a saved photo. After restart, durable recovery requires the matched dispatch claim and an active capture. If the newest claim has no confirmed capture, the result stays unavailable. Rebinding a run to another conversation does not transfer its earlier camera result. |

ToolOperability version 1 covers the registered handoff and result read. The selector schema accepts the exact request ID or a single latest-photo selector. The Android shutter stays a human action. Remote tool reads in the originating chat can receive status. The Inbox item ID stays on the phone for that read.

Android acceptance still requires a physical camera return, permission denial, rotation, process death, and real speech recognition in Local and Power. The runtime tests exercise typed and finalized microphone routes with synthetic input.
