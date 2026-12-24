> Historical: how RideTalk was planned in December 2026. The app has moved on (no ringing, groups of up to 4 riders). See [HANDOFF.md](../HANDOFF.md) for how it is now.

# RideTalk: phone-to-phone helmet intercom (design)

Date: 2026-12-14. Working name: RideTalk.

## Intent and the why

A rider and a pillion on the same motorbike want to talk to each other while riding. Each already has a Bluetooth headset fitted in their helmet. They want their two Android phones to act as the intercom. A call in the helmet should ring and be answered with the headset's normal answer-call button, then both people can talk freely, as on a phone call.

The reason for building an app rather than using a WhatsApp call: it must work with **no mobile signal or data**, as on highways or in the hills, and without dialing anyone each ride. (This is our reading. The user hasn't disputed it.)

## Users and setup

- Two people: rider and pillion. Both have Android phones with Google Play and Bluetooth helmet headsets.
- The phones are 1–2 m apart, usually in pockets, a tank bag or a phone mount.
- No iPhone support.

## Goals

- **Talking:** Full-duplex talk between two helmets, always open once answered, like a phone call. No push-to-talk.
- **Answering:** Both helmets ring, and each person answers with their headset's answer-call button. Hands stay on the bars; no touching the phone while riding.
- **Offline:** Works fully offline.
- **Pairing:** The two phones are paired once and remember each other.
- **Reconnecting:** If the link drops briefly, it recovers without anyone touching the phone.

## Non-goals

- Groups of more than two people, or bike-to-bike talk across bikes.
- Music sharing, navigation prompts, recording, or chat history.
- iPhone support.
- Accounts, servers or anything needing internet.

## Anti-goals (failure even if it "works")

- The rider has to look at or touch the phone while moving.
- It needs data or a hotspot to be switched on.
- It interferes with real phone calls, or causes a real call to be missed.
- There is noticeable echo or delay that makes talking tiring. As a target, one-way delay should stay under about 300 ms.
- Heavy battery drain makes it unusable on a 3–4 hour ride.

## Constraints and key facts

- **Answering from the headset:** Android sends the headset's answer/hang-up button to an app only when that app presents a call through the Telecom system. The app must therefore register a **self-managed `ConnectionService`** and place or receive a self-managed call. That call:
  - shows the incoming ring in the headset,
  - routes audio to the headset's call mode (Bluetooth HFP/SCO),
  - receives answer and hang-up from the headset button.
- **Audio quality:** In headset call mode, audio is phone-call quality (8–16 kHz). That is fine for voice.
- **Echo and noise:** Use the platform's voice-communication audio path (`USAGE_VOICE_COMMUNICATION`, `AcousticEchoCanceler`, `NoiseSuppressor`).
- **Background running:** The app must keep running with the screen off, using a foreground service of the phoneCall/microphone/connectedDevice types.
- **Radios that must be on (our call):** The app requires Wi-Fi, Bluetooth and Location to be **on**. Wi-Fi doesn't need to be connected to any network. Location is needed for nearby discovery on older Android versions. With Wi-Fi off, the link would share the Bluetooth radio with the headset audio and risk lag and dropouts. When something needed is off, the app says so on the Start ride screen.
- **Distribution (our call):** The app is installed directly on the two phones from an APK. It isn't published on Google Play for now, which skips Play's policy review for call-type apps. Publishing can come later.
- **Proof of concept first (our call):** Nothing in the design has been tested on real hardware yet. Build step 1 is a two-phone proof of concept. It checks that a self-managed call rings in both helmets, answers from the headset button and routes the mic over Bluetooth, on the user's actual phones and headsets. Everything else follows only once that works.
- **Fallback (decided with the user):** If the headset button can't answer the app's call on these devices, the app switches to **auto-answer**. Tapping Start ride connects both sides once the phones link up, with no button press, and audio still goes through the helmet's call mode. Hanging up then happens from the headset button if it works, or from the app. The rest of the design is unchanged.
- **Devices:** The exact phone models and headsets are still to be confirmed with the user before the proof of concept. If the headsets are motorbike intercom units such as Sena or Cardo, check their built-in rider-to-pillion intercom first.
- **Android versions:** Min SDK 26 (Android 8), which is needed for self-managed ConnectionService with full features. Target the current SDK.

## Approaches considered

1. **Google Nearby Connections (chosen).** The phones connect directly and offline. Android chooses Bluetooth or Wi-Fi Direct and upgrades to Wi-Fi when it can, which keeps Bluetooth free for the headsets. Audio is sent as a stream payload. It needs Google Play services, which both phones have. Connecting takes a few seconds.
2. **Hotspot plus UDP.** This has the lowest delay, but someone has to switch on a hotspot every ride, it drains battery, and the joining phone may use mobile data. It was rejected because it's too fiddly before a ride.
3. **Internet (WebRTC or a server).** This needs data on both phones, which defeats the purpose. Rejected.

## How it behaves (decided with the user)

### One-time pairing
Both people open the app and tap **Pair**. The phones find each other over Nearby, and both screens show the same short code to confirm. After that, each phone stores the other as its partner. A phone has a single partner, and that partner can be changed in the app.

### Starting a ride
- Either person opens the app and taps **Start ride**, normally before getting on the bike.
- The two phones connect over Nearby.
- **Both helmets ring** as an incoming call, labelled with the partner's name.
- Each person taps their headset's answer button. Their side goes live once they answer: the mic sends and the speaker plays the partner's audio. Until the second person answers, the first hears a soft waiting tone.

### Ring not answered (our call)
- If one side hasn't answered within 45 seconds, or rejects the ring, the ride doesn't start.
- The person who did answer hears a "no answer" tone, then the call ends on both phones.
- The 2-minute reconnect rule only applies after both sides have answered.

### Riding
- The channel stays open both ways like a phone call.
- The app shows a large, simple screen with the connection status, link quality, a Hang up button and battery level. Nothing else.

### Ending
A tap of the headset button (hang up) on **either** side ends the intercom for both. Both phones return to idle.

### Link drops
- If the Nearby link drops, the call stays up on both phones and a short "reconnecting" tone plays in each helmet. The phones keep trying to reconnect on their own.
- When the link comes back, audio resumes with no re-ring and no tap.
- If it can't reconnect within 2 minutes, the call ends with a distinct tone. *(The 2-minute limit is our call.)*

### Real phone calls (our call)
- A real incoming call rings normally over the intercom.
- If the person answers it, the intercom is put on hold on their phone, and the partner hears an "on hold" tone.
- When the real call ends, the intercom resumes automatically.
- Answering a real call must never be blocked or delayed by the app.

## Left to the builder

- Audio codec and framing over the Nearby stream (for example Opus at 16 kHz in 20 ms frames, or raw PCM if the link handles it), plus jitter-buffer sizing within the delay target.
- Nearby strategy (`P2P_POINT_TO_POINT` is the expected fit) and how the phones identify each other.
- How "Start ride" on one phone reaches the other phone when its app isn't open, for example a background Nearby advertiser in the foreground service while the app is "armed". A small battery cost is acceptable.
- Exact tones, the UI styling and the app name.
- Kotlin and Jetpack Compose are the default stack.
- The test approach, which must include a real two-phone test with two Bluetooth headsets.
