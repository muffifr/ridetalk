# RideTalk — handoff (2026-12-15)

## What this is
An Android app that turns the rider's and pillion's phones into an offline helmet intercom. Both Bluetooth helmets ring like a phone call, each person answers with the helmet button, and they talk full duplex. No internet is needed: the phones link directly through Google Nearby Connections (Wi-Fi/Bluetooth).

- **Design (approved by the user):** [docs/2026-12-14-ridetalk-design.md](docs/2026-12-14-ridetalk-design.md)
- **Build plan:** [docs/superpowers/plans/2026-12-14-ridetalk.md](docs/superpowers/plans/2026-12-14-ridetalk.md) (Tasks 0–8)
- **Progress ledger:** `.superpowers/sdd/2026-12-14-ridetalk/progress.md`. It's git-ignored and only exists locally. It lists every ruling (deviation from the plan) and its CI evidence.

## User decisions so far
- **Phones and headsets:** Both phones are Android and both helmets have Bluetooth headsets. **Both helmets ring**, and each person answers with their own button.
- **Fallback:** If the helmet button can't answer the app's call, use **auto-answer**: tapping Start ride connects both sides automatically.
- **Building:** The app is built **in the cloud (GitHub Actions)**, not with Android Studio. This PC has no Java or Android SDK on purpose.
- **Execution:** Claude builds the plan itself in one session (inline), with one fresh review at the end.
- **Distribution:** The app is installed directly from an APK, not through the Play Store.

## Where the code lives
- **Local:** `C:\Users\user\Desktop\SB\ridetalk`. This is a git repo on branch `main`.
- **Remote:** a **private** repo at https://github.com/muffifr/ridetalk. GitHub CLI is signed in as `muffifr` with the scopes repo and workflow.
- **Tools installed on this PC (winget):** Git at `C:\Program Files\Git\cmd`, GitHub CLI at `C:\Program Files\GitHub CLI`. Neither is on the PATH of already-open shells, so prepend them:
  - Bash: `export PATH="/c/Program Files/Git/cmd:/c/Program Files/GitHub CLI:$PATH"`
- **CI:** [.github/workflows/build.yml](.github/workflows/build.yml) runs on every push: `gradle testDebugUnitTest`, then `assembleDebug`. It uploads the `test-reports` and `ridetalk-debug-apk` artifacts. Gradle is 8.11.1 via setup-gradle; there's no wrapper jar.
- **Stack:** AGP 8.7.3, Kotlin 2.1.0, compile and target SDK 35, min SDK 26, Compose, play-services-nearby 19.3.0.

### The build loop
```bash
git push origin main
gh run list -L1                                  # get the run id
gh run watch <id> --exit-status
gh run view <id> --log-failed                    # if it failed
gh run download <id> -n ridetalk-debug-apk -D apk   # apk/ is git-ignored
```

## Status by plan task
| Task | State |
|---|---|
| 0 Toolchain / skeleton | Done. CI is green. |
| 1 Telecom proof of concept (**GATE**) | Code is built. **Waiting for the user's test on both phones** (see below). |
| 2 Wire protocol (`link/Protocol.kt`) | Done. Tests green. |
| 3 Ride session state machine (`session/RideSession.kt`) | Done. 23 tests green. |
| 4 Audio | `JitterBuffer` (adaptive, low latency), `Tones` and `AudioEngine` done. See [docs/latency.md](docs/latency.md). |
| 5 Nearby link and pairing | `PairingCode` done and green. **`NearbyLink` and `PartnerStore` not written yet.** |
| 6 Ride service wiring | Not started. |
| 7 UI and preflight | `preflight()` done and green. **Screens not written yet.** |
| 8 Release APK and ride test | Not started. |

The last green CI run was **49327083449**, at commit `2b2db15`. It ran **43 unit tests with 0 failures**, and the debug APK built. A red run (49326398916, at `6fbca07`) was observed first, before the implementations existed.

## The open gate: helmet test (Task 1)
The APK is downloaded to `apk/RideTalk-helmet-test.apk`, and the user has been sent instructions to install and test it on **each** phone:
1. Connect the helmet headset.
2. Open RideTalk and grant the permissions.
3. Tap **Ring me in 5 s** and lock the phone.
4. Check four things:
   - Does the helmet ring?
   - Does the **helmet button** answer?
   - Do they hear their own voice about 1 s later, with the phone's mic covered? That proves the helmet mic is in use.
   - Does the helmet button hang up?
5. Screenshot the log screen. It shows the phone model, Android version, permissions, `Audio route: ...`, and `ANSWERED` / `HUNG UP` lines.

**Still needed from the user:** both screenshots, the answers to the four checks for each phone, and the **headset brands**. If the headsets are Sena or Cardo, check their built-in rider–pillion intercom first.

**Gate decision** (plan Task 1, Step 5). Record it in `docs/poc-results.md`:
- **All pass:** `autoAnswer` defaults to false.
- **Button doesn't answer, but the helmet audio works:** `autoAnswer` defaults to true. This fallback is already approved by the user.
- **The helmet mic can't be used:** stop and tell the user, because the design doesn't hold.

### Likely trouble and what to try
- **The helmet doesn't ring in-band.** Self-managed calls get no system ringtone. `telecom/Ringer.kt` plays the phone ringtone instead, which reaches the helmet only over A2DP. If that isn't enough, consider auto-answer, or the androidx `core-telecom` library.
- **Audio stays on the phone's earpiece.** `RideConnection.activate()` and `onCallAudioStateChanged` force `ROUTE_BLUETOOTH`, which is deprecated on API 34+. On 34+, try `requestCallEndpointChange` with the Bluetooth `CallEndpoint`.
- **Xiaomi, Samsung and similar phones kill the service.** The user needs to set the app's battery use to "unrestricted".

## Next steps after the gate
These are in plan order. Read each task's brief in the plan; the Interfaces blocks give the exact names.
1. **Task 4 `AudioEngine`:** done, tuned for low delay. Read [docs/latency.md](docs/latency.md) before writing `NearbyLink`: send audio as per-frame `BYTES` payloads, not a `STREAM`.
2. **Task 5 `NearbyLink` and `PartnerStore`:**
   - Strategy `P2P_POINT_TO_POINT`, service id `com.ridetalk.intercom`, endpoint info `"deviceId|name"`.
   - `arm()` auto-reconnects with a 2 s backoff.
   - Add the Nearby permissions to the manifest.
3. **Task 6 `RideService`:**
   - A single-threaded event loop around `RideSession`. The effects map to the telecom, link and audio parts, and the timers are coroutines.
   - `RealCallWatcher` posts `RealCallIncoming`. When the real call ends (CALL_STATE_IDLE), post `LocalUnhold`, because Telecom doesn't unhold by itself.
   - Then the two-phone manual checklist in the plan.
4. **Task 7 UI:**
   - PairScreen, RideScreen and SettingsSheet (the `autoAnswer` toggle and Change partner).
   - **Delete `debug/PocActivity` and `debug/PocService`**, and make `MainActivity` the launcher again.
5. **Task 8:** release signing (the keystore is never committed), the ride test notes, and a README.
6. **Final:** a whole-branch review by a fresh reviewer on the most capable model (`superpowers:requesting-code-review`). Then fix Critical and Important findings test-first, and run `superpowers:finishing-a-development-branch`.

## Rulings made so far (full text in the ledger)
- **Cloud CI instead of local Gradle.** The plan's `.\gradlew.bat` commands run in CI as `gradle ...`. Several tasks' tests shared one red push.
- **Pure-logic parts were built before the Task 1 gate**, because they don't depend on hardware. The Android-facing parts of Tasks 4–7 wait for the gate.
- **`RideSession` has an extra `myName` parameter**, so `Msg.Start` carries the sender's name.
- **Extra RideSession tests:**
  - A stale HangUp or Reject is never answered, to avoid two phones messaging each other back and forth forever.
  - A dropped link while on hold comes back to OnHold.
- **The JitterBuffer overflow test** asserts that the buffer size stays ≤ maxFrames and that the oldest frames are dropped. The plan's "≤ 3" contradicted its own trim rule.
- **The NoAnswer tone has a 100 ms gap** between its two beeps.
- **The app rings itself.** It plays its own ringtone and posts its own incoming-call notification, because self-managed calls get no system ring.
- **The helmet test runs in `PocService`/`PocActivity`**, and the test screen is the launcher until Task 7.
- **The skill helper scripts weren't used** because there was no bash at the time. The ledger is kept by hand.

## Commit identity
The local git config is `RideTalk <ridetalk@users.noreply.github.com>`. Commits end with the Co-Authored-By line from the session's attribution rule.
