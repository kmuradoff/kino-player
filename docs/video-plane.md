# The video must stay on the video plane

The display composer (SurfaceFlinger + the hardware composer) puts a video layer either on the video plane
(composition type `DEVICE`, `SIDEBAND` for tunnelled playback) or draws it with the GPU (`CLIENT`). A GPU-composed
video skips the vendor picture pipeline: no PQ, no 3D LUT, no Dolby Vision, and the unit's HDR type reads 0.
Once a decoder started without the video plane it stays that way until the player is started again.

## Cause (fixed in 2.0.3)

On the MStar video plane (G0171, MT9681) the vendor decoder decides when it is configured whether its pictures go
to the video plane. It does so only when it is configured with the real surface of the window's `SurfaceView`.
Media3 prepares the player and configures the decoder as soon as `prepare()` is called. A player that was just
added to a new window (`am start --activity-clear-task`, a send from another app, coming back from another app)
has no surface yet, so Media3 (`MediaCodecVideoRenderer`, placeholder surface) configures the decoder with a
placeholder and swaps the real surface in about 80 ms later (the second `setting surface generation` line below). The
vendor decoder then keeps making ordinary buffers, the composer
draws them with the GPU, and the layer stays `CLIENT`. Whether the surface or the decoder is first decides the
start: the plain start (process killed first) had the surface first in every round of every run, the warm
process (the clear-task start) races.

Measured on G0171 (Lumen 1.0.10-beta7, 2026-12-16): `dumpsys SurfaceFlinger` every 75 ms plus logcat around
`am start --activity-clear-task` over a playing clip, five rounds with the fdeee09 build:

| round | final layer | `setting surface generation` after the new codec | `MsVdecCmaUpdateOmxHwcShm` | `HWComposerMMVideo::present: [0] used` | decoder output buffers |
|---|---|---|---|---|---|
| 1, 4, 5 | CLIENT | 2 (at configure, again ~80 ms after start) | none | none | 3037 KiB, usage `0x4000000000000933`; `MS_HIDL_Video_Set_RotateDegree ... eWinID 255 exceed limit` |
| 2, 3 | DEVICE | 1 (at configure) | one, stream id of the new decoder | `used: 1, stream id: N` | 4 KiB video-plane handles, usage `0x40000933` |

The two surface sets, the missing HWC shared-memory update and the 3 MB buffers always went together (5 of 5).
With the gate below the same test gives 1 surface set, the shm update and `used: 1` in every round (6 of 6 SDR,
8 of 8 HDR10, 8 of 8 Dolby Vision), and the same first overlay frame time (~0.55 s after the start).

Not the cause (measured, kept as hygiene): the old player's decoder is closed (`MsVdecClose`, video window
closed) 0.16 to 0.19 s after the start and its SurfaceView layer is gone at the same time, 0.15 s before the new
decoder is allocated, in failing and passing rounds alike. The old window layer (alpha transition, ~0.4 s) is
still on screen while the new layers appear in both kinds of round, and the new video layer was `DEVICE` in
some of them. The `--activity-clear-task` and `again` rows of the earlier test differ only because `again`
without a new file keeps the window and its SurfaceView: it re-reads what the start before it left behind.

## What the code does

- `SurfaceGate` / `ExoEngine.open`: `prepare()` runs only when the PlayerView's surface is valid; otherwise on
  `surfaceCreated`, one main-loop turn later (after Media3 handed the surface to the renderer), or after
  `SURFACE_WAIT_MS` (2 s) when no surface comes (a window that is not shown) so playback never waits for ever.
  `play()` is called at once, so a `pause()` right after `open()` still wins.
- `PlayerActivity.onPause` releases the engine of a finishing player, and `VideoSlot` keeps one owner of the video
  output per process (the new engine closes the old one first). Both are ordering hygiene, not the fix.
- The video is always a `SurfaceView` (PlayerView default); no TextureView, secure flag, blur or effect anywhere.
  `VideoPlaneGuardTest` keeps it that way, and keeps the one `prepare()` behind the gate.
- Tunnelled playback (`K.TUNNELING`) is a separate setting and stays off by default: in tunnel mode the sound
  skips the system mixer (volume keys do nothing).

## Tests on a host (no device)

    gradle testDebugUnitTest          # SurfaceGateTest, VideoSlotTest, VideoPlaneGuardTest, VideoPlaneCheckScriptTest
    sh tools/test/video_plane_check_test.sh

## Check on a unit

`tools/video_plane_check.sh` runs on the unit and reads the composition type of Lumen Play's `SurfaceView[...]` layer
from `dumpsys SurfaceFlinger` (first "HWC layers" table). Only with the owner's consent (it starts, restarts and
force-stops the player), with a launcher or Lumen Play in front and nothing else playing; the script's guard
refuses otherwise.

    adb shell sh -s -- layer < tools/video_plane_check.sh                    # one reading, touches nothing
    adb shell sh -s -- scenario file:///sdcard/Download/clip.mp4 6 < tools/video_plane_check.sh

`scenario` cycles three starts (plain after HOME + force-stop + codec gone; `--activity-clear-task` over the playing
player; the same start again over it, with `FILE2` a second clip in the same engine) and prints
`round=N mode=M video_layer=X hdrType=Y verdict=PASS|FAIL`; exit code 1 on any FAIL. Pass: every layer of the
player is `DEVICE` (or `SIDEBAND`). For an HDR or Dolby Vision clip set `HDR_CMD` to a command that prints the
unit's HDR type as a number and `EXPECT_HDR=1`: a reading of 0 is then a FAIL. On the RS30 / MT9681 units the
command is a script that wraps the vendor call, since the raw reply is Parcel text and never equals 0:

    v=$(service call xgimi.hardware.gmpf.IGmTvManager/default 78 | tr -s "\t " " " | cut -d" " -f4); printf %d 0x$v

Run it from a file on the unit with `</dev/null`, not through `sh -s`. On the unit, the decoder side of one start
(logcat, nothing is cleared): exactly one `MediaCodec: [c2...] setting surface generation` after
`CCodec : allocate(c2...)`, then `MsVdecCmaUpdateOmxHwcShm` and `HWComposerMMVideo::present: [0] used: 1`. A second
surface generation and no `used: 1` is this bug.

Dolby Vision profile 5 plays through our own GL render (`dovi/DoviRenderer`), its layer is not the vendor video
plane by design.
