#!/bin/sh
# Host test of the dump reader of tools/video_plane_check.sh: saved SurfaceFlinger dumps in, layer type and verdict out.
# Run: sh tools/test/video_plane_check_test.sh   (no device, no gradle)
D=$(cd "$(dirname "$0")" && pwd)
S=$D/../video_plane_check.sh
F=$D/fixtures
fail=0
check() { # fixture, expected line, expected exit code
    out=$(sh "$S" parse "$F/$1"); rc=$?
    if [ "$out" = "$2" ] && [ "$rc" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: got '$out' rc=$rc, want '$2' rc=$3"; fail=1; fi
}
check sf_device.txt                     "video_layer=DEVICE verdict=PASS" 0
check sf_sideband.txt                   "video_layer=SIDEBAND verdict=PASS" 0
check sf_client.txt                     "video_layer=CLIENT verdict=FAIL" 1
check sf_other_client.txt               "video_layer=DEVICE verdict=PASS" 0
check sf_ours_client_other_device.txt   "video_layer=CLIENT verdict=FAIL" 1
check sf_none.txt                       "video_layer=none verdict=FAIL" 1
check sf_two_one_client.txt             "video_layer=DEVICE,CLIENT verdict=FAIL" 1
# another package name is read the same way
out=$(PKG=com.example.other sh "$S" parse "$F/sf_other_client.txt"); [ "$out" = "video_layer=CLIENT verdict=FAIL" ] && echo "ok   PKG override" || { echo "FAIL PKG override: $out"; fail=1; }
# usage error
sh "$S" >/dev/null 2>&1; [ $? = 2 ] && echo "ok   usage" || { echo "FAIL usage"; fail=1; }
[ $fail = 0 ] && echo "ALL OK"
exit $fail
