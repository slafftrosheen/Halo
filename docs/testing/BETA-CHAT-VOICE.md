# Chat voice verification

The existing Voice settings own **Read new answers aloud** and **Follow words**. The assistant uses `halo_get_voice_configuration` and `halo_set_voice_configuration` with the version 1 tool contracts and preference readback for `autoReadAnswers` and `followWords`. Both preferences default to off. The output coordinator owns playback and publishes measured timing. Chat matches the conversation, interaction, and playback request before showing a selectable excerpt.

| Workflow | Expected result |
|---|---|
| Enable **Read new answers aloud** and type a message | The completed typed turn is read once after its matching chat reply commits. Opening a saved chat stays silent. |
| Ask a question with the microphone while automatic reading is enabled | The normal voice route speaks once. Home starts no second reading session. |
| Enable **Follow words** and use a voice with verified word timing | The current committed reply shows a selectable excerpt of the words being spoken. Stopping, interrupting, and changing chats remove the excerpt. |
| Use a voice without timing, or speak a streamed reply without absolute ranges | The orb indicates speech. The chat contains no timed excerpt for that playback. |
| Repeat a committed spoken reply from Home or an accessory | Both controls require the same current chat turn and audible route. The replay has a fresh playback ID and uses the previously verified speaker. If the route is unavailable, Android reports a failure. |
| Type or say “repeat your last answer” | The local native route calls `halo_repeat_last_reply` through the `halo.assistant` skill. It checks direct user authority and the current chat, then returns a visual queue receipt. The replay keeps the verified speaker and the original source for further repeats. |
| Switch chats or clear the source reply before a repeat starts | The replay is dropped and the new chat keeps its own playback. A replay with verified word timing highlights the original reply in its own chat. |
| Type or say “stop reading” during reader preparation or playback | Halo clears the reader and requests stop on its current speech output. The receipt is visual and does not replace the last answer as the repeat source. A pending reader request cannot start afterward. |
| Use “Pārtrauc lasīt”, “Перестань читать”, or “Przestań czytać” | All use the same local stop tool. Chat sends the command without needing a configured answer model. |
| Interrupt a reply while playback changes to another transaction | An interruption belongs to the audio and generation it identified. A newer reply keeps its own output. |
| Select **Follow words** with a voice that has no range callbacks | The passage remains selectable and without highlighting. A voice with verified callbacks accents the current range. |

Focused source tests cover typed receipt ordering, reopening and switching chats, microphone reply deduplication, invalid offsets, interruption, range isolation, and repeat admission. Physical Android acceptance still requires actual microphone input, a voice with verified range callbacks, Local and Power playback, and an accessory disconnect, stop or barge-in during replay.

The repeat tool uses the version 1 operability contract under `host.assistant.reply_replay`. Its empty argument schema keeps reply text, device IDs and chat selection with the replay owner. The owner checks its current source at admission and again before output. The tool exposes a new playback transaction ID with dispatched truth and uses `NEVER_REPLAY` in recovery.

`halo_stop_reading` uses the version 1 `host.assistant.speech_stop` capability with an empty argument schema. The foreground local tool requires direct authority and uses `NEVER_REPLAY`. The app reader and output coordinator share cancellation with the UI and mapped controls. The receipt confirms dispatch. In Voice Mode a terminal visual receipt carries its exact source capture so the normal listening policy can resume. Actual microphone, accessory, Android audio-focus and launcher behavior require native acceptance.

## Local commands with the answer model unavailable

| Workflow | Expected result |
|---|---|
| In Chat with the answer provider unconfigured or unavailable, send “Check battery”, “Set a timer for 120 seconds”, or “Create a widget with weather and tasks” | The composer sends the request to its existing native handler. Capability checks, approval and dispatch receipts still apply. The quick timer uses the same composer rule. |
| Attach a photo or saved article, then ask “Did my photo save?” or “What time is it?” | The typed request goes through the normal interpretation pipeline. The selected attachment is retained for a later question about it. |
| Ask for the date printed on the image or a summary of the saved article | The existing vision or article path owns the request. The composer preserves the draft when the answer provider needs setup. |
| Type or say “Cik pulkstenis?”, “Который час?”, or “Która jest godzina?” | The time comes from the device clock in its current time zone. Clock and date replies use Halo’s selected language. |
| Use the Chat microphone with answers unavailable and speech recognition ready | The input control uses the normal microphone path. If speech input needs setup, Voice settings and microphone permission remain reachable independently of Answers setup. |

This changes composer readiness and exact clock and date interpretation. Existing native tools retain their versioned contracts. Verify actual Android Send and microphone interaction with an unconfigured answer provider, the current chat locked or awaiting approval, and an attachment selected. Run the exact clock query across a time-zone change without restarting Halo.

## Saved chats and native destinations

| Workflow | Expected result |
|---|---|
| Type or say “Open Library”, “Show saved chats”, “Open Organizer”, “Open world clocks”, or “Open saved widgets” without an answer provider | The exact command requests its existing Halo page. Verify the destination renders on Android and check the grown-up gate for restricted pages. |
| Rename a chat from its detail page | The title matches in Saved chats and Library. Searching for the new name finds the same chat. Continue uses the original conversation and its saved messages. |
| Ask Halo to rename a saved chat with an available tool-capable model | Halo resolves one active chat, reads its current version and asks for approval. The result includes the stored title and its version. Verify a changed source requires a fresh read and approval. |
| Keep a detail page open while the chat moves to Trash, then restore it | The transcript disappears from the detail and Saved chats. Restore makes it readable again. If a family or lock change revokes a pending edit, reopen the chat and check its saved title. |
