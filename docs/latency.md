# Audio latency: where it comes from and the budget

Target from the design: one-way delay (mouth to partner's ear) under about **300 ms**. Aim for 150–200 ms.

## Budget, one way

| Stage | Typical | What we control |
|---|---|---|
| Helmet mic → phone (Bluetooth HFP/SCO, mSBC or CVSD) | 30–60 ms | Nothing; it's the headset and the phone's Bluetooth stack. |
| Phone mic capture (`AudioRecord`) | 10–20 ms | Read as soon as one 20 ms frame is ready. Buffer size doesn't add delay. |
| Framing | 20 ms | One 20 ms frame of raw PCM. No codec, so no codec look-ahead. |
| Phone → phone (Nearby Connections) | 5–30 ms on Wi-Fi Direct; 30–100+ ms on Bluetooth | See the link rules below. |
| Jitter buffer | 20–40 ms on a clean link | Adaptive (`audio/JitterBuffer.kt`): starts at 2 frames, drops to 1, grows only on real underruns, and drops stale frames so delay can't creep up. |
| Speaker queue (`AudioTrack`) | 40 ms | Trimmed to 2 frames with `setBufferSizeInFrames`, low-latency mode, grows only if the phone itself underruns (max 100 ms). |
| Phone → helmet speaker (Bluetooth HFP/SCO) | 30–60 ms | Nothing. |
| **Total** | **~150–250 ms** | |

Before this, the plan used a fixed 3-frame (60 ms) jitter buffer and a default `AudioTrack` queue, which is often 80–200 ms on its own, plus a playback thread paced by a 20 ms timer that drifts and stacks up delay.

## Rules for the Nearby link (Task 5, `NearbyLink`)

These matter more than anything in the audio code:

- **Send each 20 ms frame as its own `BYTES` payload. Do not use a `STREAM` payload.** Stream payloads go through a pipe with its own buffering, which can add noticeable, uncontrolled delay; per-frame `BYTES` payloads arrive as soon as they're sent. (The design doc mentions a stream payload; this replaces that.)
- **Prefer Wi-Fi.** Use `Strategy.P2P_POINT_TO_POINT` (allows the Wi-Fi Direct / hotspot upgrade) and don't set `ConnectionOptions.setLowPower(true)`. Keep Wi-Fi switched on (the preflight already demands it). Over Bluetooth the link also fights the helmets' SCO audio for the radio, which adds both delay and dropouts.
- Hand received audio straight to `AudioEngine.playIncoming` on the callback thread; don't queue it through the ride session's single-threaded coroutine.
- On the sending side, call `link.send` from the capture callback without batching frames.

## Measuring

`AudioEngine.estimatedDelayMs` gives this phone's receiving-side share (jitter buffer + speaker queue), and `AudioEngine.underruns` shows whether the link is choppy. The end-to-end check is Task 6 step 3: clap near one helmet and compare against a recording.

The helmet test (`debug/PocService`) plays your voice back **1 s late on purpose**, so you can tell your own echo apart. That delay is not the intercom's delay.
