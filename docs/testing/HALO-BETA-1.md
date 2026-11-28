# Halo 1.0-beta.1 verification

This internal candidate uses version code 3 on Android and Wear OS. Both APKs use the Android debug signing certificate. The phone APK requires Android 8.0 or later. The watch APK requires Wear OS with API level 30 or later.

| Local artifact | SHA-256 |
| --- | --- |
| `releases/halo-beta-phone.apk` | `4a398e3c509b0661c3ea1c0f7d3ada87651b4def8d69adc1c445590af2433680` |
| `releases/halo-beta-wear.apk` | `b6e19bd220dfe7baa4a6868686ea1f8af8bfbde21a6e3053bda393519dbf200b` |

### Artifact checks

Gradle assembled both APKs. Android Build Tools verified both signatures, package identifiers and versions. The phone APK contains the source identifier `72528ba21547` and the original-photo, preview-quality, Wi-Fi peer and media-count controls. All 51 packaged skill manifests matched the working tree byte for byte.

The runtime registered 384 tools across 51 enabled skills. Its audit reported zero orphaned tools, unresolved tools, duplicate executors or permission mismatches. All 50 targeted checks passed across skill ownership, assistant discovery, Study persistence and translations, workspace navigation, routine trials, Studio privacy and Wear privacy.

All 1,475 tests outside the app module passed, including 241 HeyCyan driver tests, 406 cognition runtime tests and 80 provider SDK tests.

All 49 focused app checks on the pushed source revision passed. These covered Wi-Fi recovery and peer matching, original-photo selection and stale catalog rejection, assistant device tools, Talk shortcuts, the glasses controls and Studio reference readiness. A synthetic 2400 × 1600 image with small text retained its full dimensions in the encoded Gemini, OpenAI and OpenRouter requests. The HTTP tests inspect each request and return a fixture response. Live recognition accuracy on an A2 original remains unmeasured.

Remote recognition uses up to 3,072 pixels per side, about 6.3 megapixels and a 4 MiB encoded payload. Local model preparation keeps its existing bounds. The review displays the original dimensions and the Vision receipt records the dimensions actually prepared for the model.

### Full regression results

The final `haloVerify --continue` run on source commit `72528ba21547` ran 4,467 tests. **4,427 passed and 40 failed**, with zero errors and zero skips. The initial run on this worktree had 63 failures. All 40 remaining failures are in phone shell and UI test suites.

| Remaining area | Failing checks |
| --- | ---: |
| Shell layout and Talk interactions | 19 |
| Guided help and instrument actions | 7 |
| Document, creative and Kids controls | 7 |
| Workspace layout, main surfaces and activity at large text sizes | 7 |

Failures include compact-layout geometry, prior menu entry points, action visibility, guided-help interactions and localized 200% text layouts. The five-tab and Talk shortcut smoke checks passed. The remaining regressions keep this build an internal test candidate.

Run these commands from the project root to rebuild both APKs and repeat the hardware-free tests.

```powershell
.\gradlew.bat :app:assembleDebug :wear:assembleDebug
.\gradlew.bat haloVerify --continue
```

### Phone emulator

Home, Search, Talk, Devices and Settings appeared together. Holding Talk and swiping up on Talk each opened Places. Searching for Mini and selecting it opened the Mini screen. At 200% font size the selected Room outline control scrolled fully into view. [Talk shortcut](artifacts/HALO-BETA-1/places-shortcut.png) · [Selected control at 200%](artifacts/HALO-BETA-1/selected-pane-200.png)

On Android API 37 at 720 × 1600, the keypad and Calculate button were reachable together. Entering `6+7` produced `13`. Saving the history and choosing **Open in Notes** opened a note containing `6+7 = 13`. [Calculator](artifacts/HALO-BETA-1/final-calc.png) · [Saved note](artifacts/HALO-BETA-1/final-note.png)

In Measure, entering 3 m by 4 m drew a closed room and displayed 12.00 m² of floor area and 14.00 m of wall length. The values survived a rotation to landscape and back. At 200% text size, tapping **All actions** opened the action sheet and exposed the typed-message control. [Room outline](artifacts/HALO-BETA-1/final-room.png) · [Action sheet at 200%](artifacts/HALO-BETA-1/final-actions-200.png)

### Redmi Note 13 and COLMI A2

The Android 15 Redmi accepted an in-place upgrade from `1.0-RC1` to `1.0-beta.1`. The installed candidate had SHA-256 `26625a3f4cea3850d5f36e47b3a3085ec431fb08d4a153515fc82c346b6ad8e8`. The package manager reported version code 3 and Halo launched. Bluetooth scan, Bluetooth connect and nearby Wi-Fi permissions were granted. The phone initially had Bluetooth off.

After Bluetooth was enabled, Halo connected to the saved A2. Android reported successful GATT connection, MTU negotiation and service discovery. Halo showed **Camera controls ready**. A manual inventory refresh reported 46% battery, one photo, zero videos and two audio recordings. Opening the file browser while Wi-Fi was off showed how to enable it. With Wi-Fi enabled, the peer picker discovered the matching A2 alongside nearby displays.

USB disconnected during Wi-Fi Direct testing. The phone had started with Wi-Fi off. A completed file listing, restoration of the prior Wi-Fi setting and installation of the final APK still require the Redmi connection.

### Remaining hardware and service checks

For full-resolution recognition, open the connected glasses in Devices, take a photo or use an existing one, then choose **Review a photo with halo**. Browse over Wi-Fi, select the photo and open the original. The review shows its pixel dimensions. Ask or extract text from the review to send that specific image through the configured vision model and its sharing controls. **Take a Bluetooth preview** requests the smaller firmware image for a quick look. Hands-free capture also uses the Bluetooth image.

- Exercise a real provider account through a streamed reply, a structured tool request and the resulting action receipt. Automated transport checks use local fixtures.
- Verify a completed Wi-Fi Direct catalog session and a user-selected test-file import. Check capture of new media and permission revocation during a transfer.
- On a physical Wear OS watch, verify loss and recovery of the nearby phone, continued display of a live interaction and a single response per confirmation. Check expiry and lock-screen handling.

The glasses work used the media inventory and capture flows in the [HeyCyan SDK](https://github.com/ebowwa/HeyCyanSmartGlassesSDK) and [CyanBridge](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/tree/main/android/CyanBridge). [Jaskier’s phone companion](https://github.com/jaskier-os/client-phone) informed the review of device attachments.
