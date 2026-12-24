# RideTalk: how it is now

An Android app that turns 2 to 4 phones into an offline helmet intercom. The phones link directly over Google
Nearby Connections (Bluetooth to find each other, then Wi-Fi), so no internet or mobile signal is needed.

## How a ride works
- **Pairing** is once per partner: both open Pair, see the same 4-digit code and confirm. Phones only link when both saved each other.
- **No ringing** (the user's decision): Start ride puts every linked phone straight into the call.
- **Two riders** use a point-to-point link and raw 10 ms voice. **Three or four** use a star: one phone hosts and passes the voices on. See [docs/latency.md](docs/latency.md).
- Anyone can mute or unmute anyone. Disconnecting one phone of a pair disconnects both.
- A real phone call puts the ride on hold.

## Where things are (`app/src/main/java/com/ridetalk`)
| Part | What it does |
|---|---|
| `link/NearbyLink` | Pairing, finding and linking phones, reconnecting |
| `link/Protocol`, `link/VoicePacer` | Messages between phones; keeps voice live on a slow group link |
| `session/RideSession`, `service/RideController` | What a ride does, as pure tested logic |
| `service/RideService` | The foreground service that joins link, ride, sound and notification |
| `service/HelmetRoute`, `audio/` | Helmet sound route, voice capture and playback, volumes |
| `debug/PocService` | The Helmet check's test call, and the Test log's lines |
| `ui/`, `MainActivity` | The screens |
| `update/` | In-app updates from GitHub Releases |

## Building and releasing
- GitHub Actions builds and tests every push ([build.yml](.github/workflows/build.yml)); `screens.yml` renders the screens. There is no Gradle wrapper: CI uses Gradle 8.11.1.
- A push to `main` that raises `versionName` and `versionCode` in `app/build.gradle.kts` publishes a signed release ([release.yml](.github/workflows/release.yml), [tools/release.py](tools/release.py)). Only when the user asks for one.
- `MANAGE_OWN_CALLS` looks unused but must stay: Android 14+ demands it for the services' phoneCall type.

## Not proven on real phones
Group rides, long reconnects and the helmet volume need checking on the road. The Test log (Settings, Help) has what to look at.
