#!/system/bin/sh
set -eu

assets="$1"
package="$2"
uid="$3"
apk="$4"
media="$5"
type="$6"
geometry="$7"
video_size="$8"
work=/data/adb/guise-camera-session
camera_lib=/system/lib64/libcameraservice.so
case "$(getprop ro.build.fingerprint)" in
    'Redmi/rubens/rubens:14/UP1A.231005.007/OS2.0.10.0.ULNCNXM:user/release-keys')
        supported_hash=6edbf7609afa2faac77c619e75c25bc63ee0c06f93dec33fbcd5d2bbe67634e8
        mtk_isp=1
        ;;
    'Xiaomi/star/star:14/UKQ1.240624.001/OS2.0.7.0.UKACNXM:user/release-keys')
        supported_hash=e903ca10fdd41a542a0b714ce4cc0f616542fc77489b4aed1dbc5a8f50a791f9
        mtk_isp=0
        ;;
    *) echo 'Unsupported camera firmware' >&2; exit 1 ;;
esac

test "$(id -u)" = 0
case "$package" in '*') ;; ''|*[!a-zA-Z0-9._]*) exit 1 ;; esac
case "$uid" in ''|*[!0-9]*) exit 1 ;; esac
case "$type" in IMAGE|VIDEO) ;; *) exit 1 ;; esac
case "$geometry" in ''|*[!0-9]*) exit 1 ;; esac
test "$geometry" -le 31
case "$video_size" in 640|960|1280) ;; *) exit 1 ;; esac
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
camera_status="$(dumpsys -t 2 media.camera | sed -n '1,/^Allowed user IDs:/p')"
camera_count="$(printf '%s\n' "$camera_status" | sed -n 's/^Number of camera devices: //p')"
case "$camera_count" in
    ''|0|*[!0-9]*) echo 'Could not determine the camera device count' >&2; exit 1 ;;
esac
clients="$(printf '%s\n' "$camera_status" | sed -n '/Active Camera Clients:/,/Allowed user IDs:/p')"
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
vendor=
if [ "$mtk_isp" = 1 ] && { [ "$package" = com.android.camera ] || [ "$package" = '*' ]; }; then
    test "$(getprop init.svc.camerahalserver)" = running
    test "$(sha256sum /vendor/bin/hw/camerahalserver | cut -d ' ' -f1)" = 3e0cb0e48c8871c400f6728e4bca0254937517ce1a657d07b8c4bf432f18f394
    test "$(sha256sum /vendor/lib64/hw/vendor.mediatek.hardware.camera.isphal@1.1-impl.so | cut -d ' ' -f1)" = 502f43fbe9888d2a95f54966e74996d763f91af0ff4f863ae32239d05e610c30
    vendor="$work/isp.so"
    original_vendor="$(pidof camerahalserver)"
    case "$original_vendor" in ''|*[!0-9]*) exit 1 ;; esac
fi

umask 077
mkdir "$work"
stopped=0
vendor_stopped=0
decoder=
restore() {
    trap - EXIT
    if [ -n "$decoder" ]; then
        kill "$decoder" 2>/dev/null || true
        wait "$decoder" 2>/dev/null || true
    fi
    if [ "$stopped" != 0 ]; then
        if [ "$vendor_stopped" != 0 ]; then
            start camerahalserver
        fi
        start cameraserver
        for unused in 1 2 3 4 5 6 7 8 9 10; do
            if [ "$(getprop init.svc.cameraserver)" = running ] &&
                    dumpsys -t 1 media.camera | grep -Fxq "Number of camera devices: $camera_count"; then break; fi
            sleep 1
        done
    fi
    rm -f "$work/library.so" "$work/isp.so" "$work/launcher" "$work/media"
    rmdir "$work"
    if [ "$stopped" != 0 ] && ! dumpsys -t 1 media.camera | grep -Fxq "Number of camera devices: $camera_count"; then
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
if [ -n "$vendor" ]; then
    cp "$assets/libguise_camera_isp.so" "$vendor"
    chmod 644 "$vendor"
    chcon u:object_r:vendor_file:s0 "$vendor"
fi

input=/dev/null
if [ -n "$media" ]; then
    input="$work/media"
    mkfifo "$input"
    CLASSPATH="$apk" /system/bin/app_process -Xtarget-sdk-version:34 /system/bin \
        io.github.lecheeel.guise.data.camera.RootCameraFrameProcess "$media" "$type" "$video_size" \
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
if [ -n "$vendor" ]; then
    vendor_stopped=1
    stop camerahalserver
    for unused in 1 2 3 4 5; do
        if ! kill -0 "$original_vendor" 2>/dev/null; then break; fi
        sleep 1
    done
    if kill -0 "$original_vendor" 2>/dev/null; then
        echo 'Vendor camera service did not stop' >&2
        exit 1
    fi
fi

"$work/launcher" --session "$work/library.so" "$package" "$uid" "$type" "$media" "$vendor" "$geometry" "$camera_count" 3<"$input"
