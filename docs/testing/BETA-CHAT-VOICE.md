# Chat voice verification

The existing Voice settings own **Read new answers aloud** and **Follow words**. The assistant uses `halo_get_voice_configuration` and `halo_set_voice_configuration` with the version 1 tool contracts and preference readback for `autoReadAnswers` and `followWords`. Both preferences default to off. The output coordinator owns playback and publishes measured timing. Chat matches the conversation, interaction, and playback request before showing a selectable excerpt.

| Workflow | Expected result |
|---|---|
| Enable **Read new answers aloud** and type a message | The completed typed turn is read once after its matching chat reply commits. Opening a saved chat stays silent. |
| Ask a question with the microphone while automatic reading is enabled | The normal voice route speaks once. Home starts no second reading session. |
| Enable **Follow words** and use a voice with verified word timing | The current committed reply shows a selectable excerpt of the words being spoken. Stopping, interrupting, and changing chats remove the excerpt. |
| Use a voice without timing, or speak a streamed reply without absolute ranges | The orb indicates speech. The chat contains no timed excerpt for that playback. |

Focused source tests cover typed receipt ordering, reopening and switching chats, microphone reply deduplication, invalid offsets, interruption, and range isolation. Physical Android acceptance still requires actual microphone input, an Android voice with verified range callbacks, Local and Power playback, and stop or barge-in while a range is visible.
