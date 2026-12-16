#!/bin/sh
# Lumen Play: is the video on the hardware video plane?
#
# The display composer (SurfaceFlinger + HWC) puts a video layer either on the video plane (composition type
# DEVICE, or SIDEBAND for tunnelled playback) or draws it with the GPU (CLIENT). A GPU-composed video bypasses
# the vendor picture pipeline: no PQ, no 3D LUT, no Dolby Vision, and the HDR type reads 0. This script reads the
# composition type of Lumen Play's video layer from `dumpsys SurfaceFlinger` and, on units that have one, the HDR
# type, in the launch sequences that used to end on the GPU.
#
# Runs ON the unit (root adb shell; no root needed for dumpsys on userdebug/root images):
#   adb shell sh -s -- layer              < tools/video_plane_check.sh   one reading of the layer, nothing is touched
#   adb shell sh -s -- scenario FILE [N]  < tools/video_plane_check.sh   N rounds of start modes (default 6)
# Offline (a saved dump, used by tools/test/video_plane_check_test.sh):
#   sh tools/video_plane_check.sh parse DUMP.txt
#
# Environment:
#   PKG       package of the player (default com.xgimiru.player)
#   FILE      scenario clip: file:///sdcard/Download/x.mp4 or an http(s) link (the scenario argument)
#   FILE2     optional second clip: `again` then opens it over the playing player (a new file in the same engine)
#   HDR_CMD   optional command that prints the unit's HDR type as a number (HDR/DV clips need it > 0), e.g. a vendor
#             service call wrapped in a shell function; without it only the layer is checked
#   HOME_RE   focus pattern of the launcher (default 'Launcher|Home'); the scenario only starts from it or from the player
#   WAIT      seconds to let a start settle before reading (default 8)
#
# Scenario modes per round (cycled): plain = HOME, force-stop, wait for the codec to go, normal start (the
# reference that always worked); clear-task = start over the playing player with --activity-clear-task (the case
# that used to give CLIENT); again = the same start without flags over the playing player (onNewIntent). `again` keeps
# the player window and its SurfaceView, so with one clip it only re-reads what the start before it left behind.
# Every reading prints one line `round=N mode=M video_layer=X hdrType=Y verdict=PASS|FAIL`; exit code 1 if any FAIL.
#
# SAFETY: the scenario sends keys, starts and force-stops the player. Run it only on a unit whose owner agreed, with
# a launcher or our own player in front and nothing else playing; the guard below refuses otherwise.

PKG=${PKG:-com.xgimiru.player}
HOME_RE=${HOME_RE:-Launcher|Home}
WAIT=${WAIT:-8}

# composition types of our SurfaceView layers in the first "HWC layers" table, comma separated; "none" if there is no
# such layer. Reads a dump on stdin. Layer names are cut by the dump ("SurfaceView[com.pkg/com[...]Activity](BLAST)#88"),
# the first 30 characters are always kept, the row below the name has the type as its third column.
layer_comp() {
    awk -F'|' -v pkg="$PKG" '
        /HWC layers:/ { on = 1; next }
        on && /^Planner|^h\/w composer state/ { on = 0 }
        on && index($0, " SurfaceView[" pkg "/") == 1 { want = 1; next }
        on && want { if (NF > 3) { t = $3; gsub(/ /, "", t); out = (out == "" ? t : out "," t) } want = 0 }
        END { print (out == "" ? "none" : out) }'
}

# PASS = at least one of our video layers and every one of them on the plane
verdict() {
    case "$1" in
        none|"") echo FAIL ;;
        *CLIENT*|*SOLID_COLOR*|*CURSOR*|*INVALID*) echo FAIL ;;
        *) echo PASS ;;
    esac
}

hdr_type() {
    if [ -n "$HDR_CMD" ]; then sh -c "$HDR_CMD" 2>/dev/null | tr -d '\r\n'; else echo n/a; fi
}

read_layer() { dumpsys SurfaceFlinger | layer_comp; }

guard() {
    f=$(dumpsys window | grep mCurrentFocus)
    p=$(dumpsys audio | grep 'AudioPlaybackConfiguration piid' | grep 'state:started' | grep -v USAGE_ASSISTANCE_SONIFICATION)
    case "$f" in
        *"$PKG/"*) ;;
        *) echo "$f" | grep -Eq "$HOME_RE" || { echo "GUARD ABORT: focus is $f"; return 3; } ;;
    esac
    if [ -n "$p" ]; then
        # our own player may be the one playing
        echo "$p" | grep -qv "$PKG" && { echo "GUARD ABORT: audio playing: $p"; return 3; }
    fi
    echo "GUARD OK"
}

mime_of() {
    case "$1" in *.mkv) echo video/x-matroska ;; *.m3u8) echo application/x-mpegURL ;; *) echo video/mp4 ;; esac
}

start() { # extra flags in $1, clip in $2 (default FILE)
    f=${2:-$FILE}
    am start -a android.intent.action.VIEW -d "$f" -t "$(mime_of "$f")" -n "$PKG/.PlayerActivity" $1 >/dev/null 2>&1
}

wait_no_codec() {
    n=0
    while [ $n -lt 10 ] && dumpsys media.resource_manager | grep -q "Name: c2"; do sleep 1; n=$((n + 1)); done
}

reading() { # round mode
    sleep "$WAIT"
    c=$(read_layer); h=$(hdr_type); v=$(verdict "$c")
    # a clip with HDR needs an HDR type above 0 when a command for it is given; the clip is the caller's choice
    if [ "$h" != "n/a" ] && [ "${EXPECT_HDR:-0}" = 1 ] && [ "${h:-0}" = 0 ]; then v=FAIL; fi
    echo "round=$1 mode=$2 video_layer=$c hdrType=$h verdict=$v"
    [ "$v" = PASS ]
}

scenario() {
    FILE=${FILE:?FILE}; rounds=${1:-6}; fails=0; i=1
    guard || exit 3
    # round 1 is plain: it also starts playback for the modes that need a playing player
    while [ $i -le "$rounds" ]; do
        case $((i % 3)) in
            1) mode=plain ;;
            2) mode=clear-task ;;
            0) mode=again ;;
        esac
        guard >/dev/null || { guard; exit 3; }
        case "$mode" in
            plain)
                input keyevent KEYCODE_HOME; sleep 1
                am force-stop "$PKG"; wait_no_codec; sleep 1
                start "" ;;
            clear-task) start "--activity-clear-task" ;;
            again) start "" "${FILE2:-$FILE}" ;;
        esac
        reading $i $mode || fails=$((fails + 1))
        i=$((i + 1))
    done
    input keyevent KEYCODE_HOME
    echo "summary rounds=$rounds fails=$fails"
    [ "$fails" = 0 ]
}

case "$1" in
    layer)    c=$(read_layer); echo "video_layer=$c hdrType=$(hdr_type) verdict=$(verdict "$c")"; [ "$(verdict "$c")" = PASS ] ;;
    parse)    c=$(layer_comp < "$2"); echo "video_layer=$c verdict=$(verdict "$c")"; [ "$(verdict "$c")" = PASS ] ;;
    scenario) FILE=${2:-$FILE}; scenario "${3:-6}" ;;
    *) echo "usage: sh video_plane_check.sh layer | scenario FILE [rounds] | parse DUMP"; exit 2 ;;
esac
