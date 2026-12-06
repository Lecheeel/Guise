#!/system/bin/sh
set -eu

assets="$1"
package="$2"
uid="$3"
apk="$4"
media="$5"
type="$6"
work=/data/adb/guise-camera-session
camera_lib=/system/lib64/libcameraservice.so
supported_hash=6edbf7609afa2faac77c619e75c25bc63ee0c06f93dec33fbcd5d2bbe67634e8

test "$(id -u)" = 0
case "$package" in ''|*[!a-zA-Z0-9._]*) exit 1 ;; esac
case "$uid" in ''|*[!0-9]*) exit 1 ;; esac
case "$type" in IMAGE|VIDEO) ;; *) exit 1 ;; esac
read -r actual_hash ignored <<EOF
$(sha256sum "$camera_lib")
EOF
if [ "$actual_hash" != "$supported_hash" ]; then
    echo 'Unsupported CameraService binary' >&2
    exit 1
fi
if [ "$(getprop init.svc.cameraserver)" != running ]; then
    echo 'CameraService is unavailable' >&2
    exit 1
fi
clients="$(dumpsys media.camera | sed -n '/Active Camera Clients:/,/Allowed user IDs:/p')"
if [ -z "$clients" ]; then
    echo 'Could not verify that CameraService is idle' >&2
    exit 1
fi
if printf '%s\n' "$clients" | grep -q 'Client Package Name'; then
    echo 'CameraService has an open client' >&2
    exit 1
fi
original="$(pidof cameraserver)"
case "$original" in ''|*[!0-9]*) exit 1 ;; esac

umask 077
mkdir "$work"
stopped=0
decoder=
restore() {
    trap - EXIT
    if [ -n "$decoder" ]; then
        kill "$decoder" 2>/dev/null || true
        wait "$decoder" 2>/dev/null || true
    fi
    if [ "$stopped" != 0 ]; then
        start cameraserver
        for unused in 1 2 3 4 5 6 7 8 9 10; do
            if [ "$(getprop init.svc.cameraserver)" = running ] &&
                    service check media.camera | grep -q ': found'; then break; fi
            sleep 1
        done
    fi
    rm -f "$work/library.so" "$work/launcher" "$work/media"
    rmdir "$work"
    if [ "$stopped" != 0 ] && ! service check media.camera | grep -q ': found'; then
        echo 'CameraService restore timed out' >&2
        exit 1
    fi
}
trap restore EXIT
trap 'exit 130' HUP INT TERM

cp "$assets/libguise_camera_diag.so" "$work/library.so"
cp "$assets/camera-service-probe-launcher" "$work/launcher"
chmod 644 "$work/library.so"
chmod 700 "$work/launcher"
chcon u:object_r:system_lib_file:s0 "$work/library.so"
chcon u:object_r:shell_data_file:s0 "$work/launcher"

input=/dev/null
if [ -n "$media" ]; then
    input="$work/media"
    mkfifo "$input"
    CLASSPATH="$apk" /system/bin/app_process -Xtarget-sdk-version:34 /system/bin \
        io.github.lecheeel.guise.data.camera.RootCameraFrameProcess "$media" "$type" \
        </dev/null >"$input" &
    decoder=$!
fi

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

"$work/launcher" --session "$work/library.so" "$package" "$uid" "$type" "$media" 3<"$input"
