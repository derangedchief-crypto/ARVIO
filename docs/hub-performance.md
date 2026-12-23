# Measuring the Hub on TV and phone

Use `com.arvio.tv.test` on each device. Capture only the monotonic millisecond
markers: `adb logcat -v raw -s HubTiming:I`. The markers contain no profile,
title, account or URL fields. Only internal-test builds emit them.

For each run record device, Android version, build, network, cache state,
autoplay setting, and whether a home server is configured. Compare like with
like. Use a fresh process for cold launches and a second visit for warm ones;
do not clear customer data. Report median and p95 separately for TV and phone.

| Interval | Start | End |
| --- | --- | --- |
| Process to resolved startup state | `process_start` | `startup_state_ready` |
| Activation with provider data | `activation_submit` | `activation_complete` |
| Profile to first Home frame with real items | `profile_select` | `home_content_frame` |
| Home Play to source search | `home_play` | `sources_start` |
| Provider source discovery | `sources_start` | `vod_results` |
| Plugin discovery | `cloud_search` | first `plugin_results` |
| Player entry to video | `player_load` | `first_video_frame` |
| End-to-end autoplay | `home_play` | `first_video_frame` |

Use a provider hit and an authorized Cloud-only title, including a resumed
episode. Record manual source selection separately: user dwell time is part of
the end-to-end interval. A source result is not a rendered frame. The Home
marker identifies Compose content, not completed image decoding or input latency.
Record abandoned attempts and failures rather than combining their markers with
the next launch. Check remote selection and Back on TV and touch on the phone.

`MovieVodVerificationTest.largeCatalogueFusedTitlesAndDistinctMisses` measures
repository lookup in Robolectric with a 12,000-title synthetic provider library,
one cold fused-title hit and 31 distinct warm misses. Its `VOD_BENCH` line is
in the Gradle test XML. This isolates title matching from provider latency.

Set `HUB_INPUT_BENCH=1` when running `HubHomeLayoutTest` to record the
`INPUT_BENCH` lines. These are host-side Robolectric input round trips, using
the already-mounted two-profile chooser and Home Play button. Each action
gets five warmups and 21 measured samples, each checked for exactly one
callback. The interval includes test dispatch and waiting for Compose idle.
It excludes navigation, account loading, video preparation and device display
latency. Compare runs on the same host, with the same artwork fixtures.
