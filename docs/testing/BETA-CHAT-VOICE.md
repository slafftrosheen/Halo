# Chat voice verification

The existing Voice settings own **Read new answers aloud** and **Follow words**. The assistant uses `halo_get_voice_configuration` and `halo_set_voice_configuration` with the version 1 tool contracts and preference readback for `autoReadAnswers` and `followWords`. Both preferences default to off. The output coordinator owns playback and publishes measured timing. Chat matches the conversation, interaction, and playback request before showing a selectable excerpt.

| Workflow | Expected result |
|---|---|
| Enable **Read new answers aloud** and type a message | The completed typed turn is read once after its matching chat reply commits. Opening a saved chat stays silent. |
| Ask a question with the microphone while automatic reading is enabled | The normal voice route speaks once. Home starts no second reading session. |
| Enable **Follow words** and use a voice with verified word timing | The current committed reply shows a selectable excerpt of the words being spoken. Stopping, interrupting, and changing chats remove the excerpt. |
| Use a voice without timing, or speak a streamed reply without absolute ranges | The orb indicates speech. The chat contains no timed excerpt for that playback. |
| Repeat a committed spoken reply from Home or an accessory | Both controls require the same current chat turn and audible route. The replay has a fresh playback ID and uses the previously verified speaker. If the route is unavailable, Android reports a failure. |
| Switch chats or clear the source reply before a repeat starts | The replay is dropped and the new chat keeps its own playback. A replay with verified word timing highlights the original reply in its own chat. |

Focused source tests cover typed receipt ordering, reopening and switching chats, microphone reply deduplication, invalid offsets, interruption, range isolation, and repeat admission. Physical Android acceptance still requires actual microphone input, a voice with verified range callbacks, Local and Power playback, and an accessory disconnect, stop or barge-in during replay.
