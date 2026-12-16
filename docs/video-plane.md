# The video must stay on the video plane

The display composer (SurfaceFlinger + the hardware composer) puts a video layer either on the video plane
(composition type `DEVICE`, `SIDEBAND` for tunnelled playback) or draws it with the GPU (`CLIENT`). A GPU-composed
video skips the vendor picture pipeline: no PQ, no 3D LUT, no Dolby Vision, and the unit's HDR type reads 0.
Once the composer chose `CLIENT` for a layer it keeps it until the layer is recreated.

## Cause (fixed in 2.0.3)

Two video outputs alive at once. A finishing `PlayerActivity` released its engine only in `onDestroy`, which Android
runs after the activity that replaces it (`am start --activity-clear-task`, a send from another app) has already
been created. So the new engine opened its decoder and SurfaceView layer while the old decoder and the old layer
still held the video plane, and the composer put the new layer on the GPU.

- `PlayerActivity.onPause`: a finishing player saves its position and releases the engine at once.
- `VideoSlot`: one owner of the video output per process. An engine claims the slot first thing in its `init`;
  the claim closes the previous owner (on the calling thread, before the new decoder is built). `release()` of
  both engines is idempotent, so the later `onDestroy` of the old activity does nothing twice.
- Not a cause: the video is always a `SurfaceView` (PlayerView default); no TextureView, secure flag, blur or
  effect anywhere. `VideoPlaneGuardTest` keeps it that way.
- Tunnelled playback (`K.TUNNELING`) is a separate setting and stays off by default: in tunnel mode the sound
  skips the system mixer (volume keys do nothing). It would also put the layer on a sideband stream, but it is not
  needed for `DEVICE`.

## Tests on a host (no device)

    gradle testDebugUnitTest          # VideoSlotTest, VideoPlaneGuardTest, VideoPlaneCheckScriptTest
    sh tools/test/video_plane_check_test.sh

## Check on a unit

`tools/video_plane_check.sh` runs on the unit and reads the composition type of Lumen Play's `SurfaceView[...]` layer
from `dumpsys SurfaceFlinger` (first "HWC layers" table). Only with the owner's consent (it starts, restarts and
force-stops the player), with a launcher or Lumen Play in front and nothing else playing; the script's guard
refuses otherwise.

    adb shell sh -s -- layer < tools/video_plane_check.sh                    # one reading, touches nothing
    adb shell sh -s -- scenario file:///sdcard/Download/clip.mp4 6 < tools/video_plane_check.sh

`scenario` cycles three starts (plain after HOME + force-stop + codec gone; `--activity-clear-task` over the playing
player; the same start again over it) and prints `round=N mode=M video_layer=X hdrType=Y verdict=PASS|FAIL`; exit
code 1 on any FAIL. Pass: every layer of the player is `DEVICE` (or `SIDEBAND`). For an HDR or Dolby Vision clip set
`HDR_CMD` to a command that prints the unit's HDR type (a vendor service call on units that have one) and
`EXPECT_HDR=1`: a reading of 0 is then a FAIL. Dolby Vision profile 5 plays through our own GL render
(`dovi/DoviRenderer`), its layer is not the vendor video plane by design.
