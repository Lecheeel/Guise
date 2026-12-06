#!/system/bin/sh
set -eu

work=/data/local/tmp/guise-camera-load
camera_lib=/system/lib64/libcameraservice.so
supported_hash=6edbf7609afa2faac77c619e75c25bc63ee0c06f93dec33fbcd5d2bbe67634e8

test "$(id -u)" = 0
read -r actual_hash ignored <<EOF
$(sha256sum "$camera_lib")
EOF
if [ "$actual_hash" != "$supported_hash" ]; then
    echo 'Unsupported libcameraservice build' >&2
    exit 1
fi
if [ "$(getprop init.svc.cameraserver)" != running ]; then
    echo 'CameraService must be managed by init before running the probe' >&2
    exit 1
fi
clients="$(dumpsys media.camera | sed -n '/Active Camera Clients:/,/Allowed user IDs:/p')"
if printf '%s\n' "$clients" | grep -q 'Client Package Name'; then
    echo 'Close active camera sessions before running the probe' >&2
    exit 1
fi
original="$(pidof cameraserver)"
case "$original" in
    ''|*[!0-9]*) exit 1 ;;
esac

cd "$work"
mkdir running
runner=
stopped=0
old_flag="$(getprop debug.guise.camera.root_probe)"
restore() {
    trap - EXIT
    setprop debug.guise.camera.root_probe "$old_flag" || echo "Could not restore the probe flag" >&2
    if [ -n "$runner" ]; then
        kill "$runner" 2>/dev/null || true
        wait "$runner" 2>/dev/null || true
    fi
    rmdir running || true
    if [ "$stopped" = 0 ]; then return; fi
    start cameraserver
    for unused in 1 2 3 4 5 6 7 8 9 10; do
        if [ "$(getprop init.svc.cameraserver)" = running ] &&
                service check media.camera | grep -q ': found'; then
            printf 'Original CameraService restored (PID %s)\n' "$(pidof cameraserver)"
            return
        fi
        sleep 1
    done
    echo 'CameraService restore timed out' >&2
    exit 1
}
trap restore EXIT
trap 'exit 130' HUP INT TERM

stopped=1
stop cameraserver
for unused in 1 2 3 4 5; do
    if ! kill -0 "$original" 2>/dev/null; then break; fi
    sleep 1
done
if kill -0 "$original" 2>/dev/null; then
    echo 'CameraService did not stop' >&2
    exit 1
fi

setprop debug.guise.camera.root_probe 1
timeout 60 ./camera-service-probe-launcher --camera &
runner=$!
status=0
wait "$runner" || status=$?
runner=
case "$status" in
    0|124|143) ;;
    *) exit "$status" ;;
esac
