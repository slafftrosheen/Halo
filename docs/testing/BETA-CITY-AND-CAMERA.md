# Beta verification for city sources and phone capture

| Workflow | Canonical owner | Assistant operation and expected result |
|---|---|---|
| Choose a fixed city or follow the phone for Today | Offline city catalogue and collector repository | Read `halo_today_overview` for the settings version, find a fixed city with `halo_clock_query`, and save with `halo_today_weather_city`. An explicit phone-location request can opt into following. A saved city returns its version. |
| Follow the phone for weather or air and pollen | Collector repository and foreground city lookup | Read the exact source ID and version and use `halo_source_save`. Confirm foreground phone location, switch to another city, and observe a new version while fixed and disabled sources keep their city. Verify that a manual city edit wins over a pending location lookup. |
| Take a picture for Halo | Android camera activity and local capture store | Ask Halo to take a photo. Confirm the handoff, take the picture in Android's camera, then read the exact `halo_native_result` request. A completed capture returns its Inbox object ID. Test permission denial, cancellation, rotation and process death with a fresh request each time. |

These workflows use ToolOperability version 1 for typed text and finalized voice. Automatic city lookup runs in the foreground with granted Android location access. It resolves a coarse fix to a bundled city locally and preserves the last matched city when a fix is unavailable. The weather and air sources send city coordinates to Open-Meteo through the existing Power and connected-services policy. Phone-following sources exclude Kids sharing. The camera grants Android's camera app access to one owned output URI. Capture still needs the user to press the shutter. A pending request stays dispatched, and a lost request has an unknown outcome.

The regression suites cover exact city and receipt IDs, revision conflicts, old records without a location setting, cached forecasts, owned camera output, and registered tool metadata. Use the same workflows in each processing mode when checking a release.

| Device acceptance | Local typed | Local spoken | Power typed | Power spoken |
|---|---|---|---|---|
| Today and city sources | Pending | Pending | Pending | Pending |
| Camera and Inbox readback | Pending | Pending | Pending | Pending |

The physical camera, Android location fix, speech recognition and live provider checks require a connected device and an authorized provider where applicable. [Internal beta baseline](HALO-BETA-1.md)
