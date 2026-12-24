# Audio latency: where it comes from and the budget

Target from the design: one-way delay (mouth to partner's ear) under about **300 ms**. Aim for 150–200 ms.

## Budget, one way

| Stage | Typical | What we control |
|---|---|---|
| Helmet mic → phone (Bluetooth HFP/SCO, mSBC or CVSD) | 30–60 ms | Nothing; it's the headset and the phone's Bluetooth stack. |
| Phone mic capture (`AudioRecord`) | 10–20 ms | Read as soon as one 10 ms frame is ready. Buffer size doesn't add delay. |
| Framing | 10 ms | One 10 ms frame (was 20 ms before v0.2.8). Packed as ADPCM, which has no look-ahead. |
| Phone → phone (Nearby Connections) | 5–30 ms on Wi-Fi Direct; 30–100+ ms on Bluetooth | See the link rules below. |
| Jitter buffer | 20–30 ms on a clean link | Adaptive (`audio/JitterBuffer.kt`): starts at 3 × 10 ms, drops to 2, grows only on real underruns. Extra delay left by a burst (the link stalls, then delivers a pile of frames at once) is skipped during the next pause in speech, so it drains within a pause (steady wind noise counts as speech and makes that take several seconds). A rider who mutes doesn't grow the buffer. |
| Speaker queue (`AudioTrack`) | 20 ms | Trimmed to 2 × 10 ms with `setBufferSizeInFrames`, low-latency mode, grows only if the phone itself underruns (max 100 ms). |
| Phone → helmet speaker (Bluetooth HFP/SCO) | 30–60 ms | Nothing. |
| **Total** | **~120–220 ms** | |

v0.2.8 cut roughly 40–50 ms from what we control (10 ms frames, smaller cushions) and stopped bursts from leaving 100+ ms of extra delay behind for many seconds (the old catch-up won back only 20 ms every 2 s). A 20 ms frame from a phone still on an older version is split into two 10 ms frames, but an older phone cannot play the new 10 ms frames: **both phones need v0.2.8 or later.** Group rides changed the link and the voice messages again, so every phone needs the same version from then on.

Before this, the plan used a fixed 3-frame (60 ms) jitter buffer and a default `AudioTrack` queue, which is often 80–200 ms on its own, plus a playback thread paced by a 20 ms timer that drifts and stacks up delay.

## Two phones: the original system

Since 0.3.4 a ride between two phones runs as it did in 0.2.11 (the user's decision, after 0.3.0-0.3.3 were seconds late on real phones): `Strategy.P2P_POINT_TO_POINT`, one raw 10 ms frame per message, nothing held back. Only once a second the other phone confirms a message, to show the round trip in the Test log. The star, packed voice and `VoicePacer` below are for three or four riders. Adding a third rider therefore relinks everyone.

## Rules for the Nearby link (Task 5, `NearbyLink`)

These matter more than anything in the audio code:

- **Send voice as `BYTES` payloads, one 10 ms frame each in a pair. Do not use a `STREAM` payload.** Stream payloads go through a pipe with its own buffering, which can add noticeable, uncontrolled delay; per-frame `BYTES` payloads arrive as soon as they're sent. (The design doc mentions a stream payload; this replaces that.)
- **Prefer Wi-Fi.** Three or four riders need `Strategy.P2P_STAR` (one host, several guests; the point-to-point strategy allows one link only). Don't set `ConnectionOptions.setLowPower(true)`. Keep Wi-Fi switched on (the preflight already demands it). Over Bluetooth the link also fights the helmets' SCO audio for the radio, which adds both delay and dropouts.
- Hand received audio straight to `AudioEngine.playIncoming` on the callback thread; don't queue it through the ride session's single-threaded coroutine.
- On the sending side, call `link.send` from the capture callback. Only a group batches frames (below).
- **Never let voice queue up in Nearby.** `sendPayload` has an unlimited, strictly ordered queue. A link that carries only half the voice (Bluetooth sharing the radio with a helmet, or weak Wi-Fi) is 10 s behind after 20 s, and nothing on the receiving side can win that back. So the receiving phone confirms voice every 50 ms (`Msg.Heard`), and `VoicePacer` leaves out new voice while the oldest unconfirmed message is over 1.5 s old or more messages are under way than the link delivers in time. **Slow answers alone must never cost voice:** 0.3.2 used 400 ms, and on real phones whose Wi-Fi link took about a second there and back it threw away 9 of 10 messages. The voice then has gaps but stays live. Both phones need a version with this; an older phone never confirms, so voice to it is not held back.
- **Voice is packed to a quarter** (`audio/Adpcm.kt`, 4 bits a sample, no added delay) for every phone that confirms, and two 10 ms frames go in one message (+10 ms), four (+30 ms) while the round trip is over 500 ms, since each message has a cost of its own. That is what keeps the gaps rare on Bluetooth.

## Groups (3 or 4 riders)

One phone hosts and every guest is linked to it alone. The host passes each guest's voice on to the other guests as it arrives, without mixing, so a guest-to-guest voice takes two hops and each phone can mute one person by itself. What that costs:

- Guest to guest adds one more phone-to-phone hop (5-30 ms on Wi-Fi). Host to guest is the same as in a pair.
- Packed voice is about 64 kbit/s, plus what each message costs. With four riders the host receives 3 voices and sends 9: roughly 1 Mbit/s. That still wants Wi-Fi; over Bluetooth expect dropouts. This is why `MAX_RIDERS` is 4. Not measured on real phones yet.

## Measuring

During a ride the Test log shows, every 10 s, the delay buffered on this phone, late frames, skipped frames, speaker underruns and voice messages **not sent because the link was behind** (a growing number means the link is too slow for the voice), the last **round trip** of voice and its confirmation, and it logs **Link speed** whenever Nearby changes the radio: *fast (Wi-Fi)* is what we want; *medium (Bluetooth)* adds delay and fights the helmet for the radio.

`AudioEngine.estimatedDelayMs` gives this phone's receiving-side share (jitter buffer + speaker queue), and `AudioEngine.underruns` shows whether the link is choppy. The end-to-end check is Task 6 step 3: clap near one helmet and compare against a recording.

The helmet test (`debug/PocService`) plays your voice back **1 s late on purpose**, so you can tell your own echo apart. That delay is not the intercom's delay.
