"""Build the K50 camera extension against the Android 14 platform ABI."""

from argparse import ArgumentParser
import base64
from concurrent.futures import ThreadPoolExecutor
import hashlib
import os
from pathlib import Path, PurePosixPath
import shutil
import subprocess
import tarfile
import tempfile
import urllib.request

FINGERPRINT = "Redmi/rubens/rubens:14/UP1A.231005.007/OS2.0.10.0.ULNCNXM:user/release-keys"
CAMERA_LIBRARY_SHA256 = "6edbf7609afa2faac77c619e75c25bc63ee0c06f93dec33fbcd5d2bbe67634e8"
SNAPSHOTS = {
    30: "5f9884aa352825291757dfd6694b874ad8c1805e",
    34: "c8a125b446f5bb1e6a1ef0816f429f95508d74db",
}
SOURCE = Path(__file__).resolve().parent
PLATFORM_LIBRARIES = {
    "libc++.so": "vndk-sp",
    "libutils.so": "vndk-sp",
    "libbinder.so": "vndk-core",
    "libui.so": "vndk-core",
    "libjpeg.so": "vndk-core",
}


def long_path(path):
    return Path("\\\\?\\" + str(path)) if os.name == "nt" else path


def headers(output, version):
    root = output / f"headers-v{version}"
    marker = root / ".revision"
    if marker.exists() and marker.read_text().strip() == SNAPSHOTS[version]:
        return root

    url = (
        f"https://android.googlesource.com/platform/prebuilts/vndk/v{version}"
        f"/+archive/{SNAPSHOTS[version]}/arm64/include.tar.gz"
    )
    print(f"Downloading VNDK v{version} platform headers", flush=True)
    with tempfile.TemporaryFile() as archive:
        with urllib.request.urlopen(url, timeout=90) as response:
            shutil.copyfileobj(response, archive)
        archive.seek(0)
        with tarfile.open(fileobj=archive, mode="r:gz") as snapshot:
            for member in snapshot:
                relative = PurePosixPath(member.name)
                if member.isfile() and relative.suffix in {".h", ".hpp", ".inc"}:
                    if relative.is_absolute() or ".." in relative.parts or "\\" in member.name:
                        raise ValueError(f"Invalid archive path {member.name!r}")
                    destination = long_path(root.joinpath(*relative.parts))
                    destination.parent.mkdir(parents=True, exist_ok=True)
                    with destination.open("wb") as header:
                        shutil.copyfileobj(snapshot.extractfile(member), header)
    marker.write_text(SNAPSHOTS[version] + "\n", encoding="ascii")
    return root


def tool(path):
    return str(path.with_suffix(".exe") if os.name == "nt" else path)


def platform_include_dirs(v30, v34):
    native = (
        "frameworks/native/libs/binder/include",
        "frameworks/native/libs/binder/ndk/include_cpp",
        "frameworks/native/libs/math/include",
        "frameworks/native/libs/nativebase/include",
        "frameworks/native/libs/ui/include",
        "hardware/libhardware/include",
        "external/libjpeg-turbo",
        "system/core/libcutils/include",
        "system/core/libcutils/include_vndk",
        "system/core/libutils/include",
        "system/core/libsystem/include",
        "system/libbase/include",
        "system/libfmq/base",
        "system/libhidl/base/include",
        "system/logging/liblog/include_vndk",
        "system/media/camera/include",
    )
    result = [v34 / path for path in native if (v34 / path).is_dir()]
    result.extend((v34 / "generated-headers/hardware/interfaces/graphics/common").glob(
        "aidl/*/gen/include"
    ))
    result.extend((v30 / "generated-headers/hardware/interfaces/graphics/common").glob(
        "*/*/gen"
    ))
    return [argument for path in result for argument in ("-isystem", path.as_posix())]


def platform_libraries(output, sdk, serial):
    if serial is not None:
        adb = [tool(sdk / "platform-tools/adb"), "-s", serial]
        target = subprocess.check_output(
            [*adb, "shell", "getprop", "ro.build.fingerprint"], text=True
        ).strip()
        if target != FINGERPRINT:
            raise SystemExit("The connected device is outside this extension's K50 build.")
        libs = output / "platform-libs"
        libs.mkdir(exist_ok=True)
        for name in (*PLATFORM_LIBRARIES, "libcameraservice.so"):
            subprocess.run([*adb, "pull", f"/system/lib64/{name}", str(libs / name)], check=True)
        if hashlib.sha256((libs / "libcameraservice.so").read_bytes()).hexdigest() != CAMERA_LIBRARY_SHA256:
            raise SystemExit("The connected device uses a different libcameraservice binary.")
        return libs

    libs = output / "vndk-34" / SNAPSHOTS[34]
    libs.mkdir(parents=True, exist_ok=True)

    def download(item):
        name, kind = item
        destination = libs / name
        if destination.exists():
            return
        url = (
            "https://android.googlesource.com/platform/prebuilts/vndk/v34"
            f"/+/{SNAPSHOTS[34]}/arm64/arch-arm64-armv8-a/shared/{kind}/{name}?format=TEXT"
        )
        with urllib.request.urlopen(url, timeout=60) as response:
            binary = base64.b64decode(response.read(), validate=True)
        if not binary.startswith(b"\x7fELF"):
            raise ValueError(f"Invalid ELF dependency {name}")
        destination.write_bytes(binary)

    with ThreadPoolExecutor(max_workers=5) as executor:
        list(executor.map(download, PLATFORM_LIBRARIES.items()))
    return libs


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", required=True, type=Path)
    parser.add_argument("--ndk", required=True)
    parser.add_argument("--serial", help="Link against the matching connected test device.")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    sdk = args.sdk.resolve()
    output = args.out.resolve()
    output.mkdir(parents=True, exist_ok=True)

    ndk = sdk / "ndk" / args.ndk / "toolchains/llvm/prebuilt"
    prebuilt = list(ndk.iterdir())
    if len(prebuilt) != 1:
        raise SystemExit("Could not select the installed NDK host toolchain.")
    bins = prebuilt[0] / "bin"
    includes = platform_include_dirs(headers(output, 30), headers(output, 34))
    libs = platform_libraries(output, sdk, args.serial)

    # The NDK uses __ndk1 while this platform build exports libc++ symbols in __1.
    abi_header = output / "PlatformLibcpp.h"
    abi_header.write_text(
        "#include <__config_site>\n"
        "#undef _LIBCPP_ABI_NAMESPACE\n"
        "#define _LIBCPP_ABI_NAMESPACE __1\n"
        "#define _LIBCPP_VERBOSE_ABORT(...) __builtin_abort()\n",
        encoding="ascii",
    )
    target = ("--target=aarch64-linux-android34", "-O2", "-Wall", "-Wextra", "-Werror")
    subprocess.run([
        tool(bins / "clang++"), *target, "-std=c++17", "-shared", "-fPIC",
        "-fno-rtti", "-fno-exceptions", "-nostdlib++", "-include", str(abi_header),
        *includes, str(SOURCE / "CameraOutputProbe.cpp"), str(SOURCE / "FrameWriter.cpp"),
        str(SOURCE / "FrameSource.cpp"), str(SOURCE / "JpegEncoder.cpp"), str(SOURCE / "GpuYuvWriter.cpp"),
        "-Wl,-z,defs", "-Wl,--allow-shlib-undefined", "-ldl", "-llog", "-lEGL", "-lGLESv3",
        *[str(libs / name) for name in PLATFORM_LIBRARIES],
        "-o", str(output / "libguise_camera_diag.so"),
    ], check=True)
    subprocess.run([
        tool(bins / "clang++"), *target, "-std=c++17", "-shared", "-fPIC",
        "-fno-rtti", "-fno-exceptions", "-nostdlib++", "-include", str(abi_header),
        *includes, str(SOURCE / "VendorIsp.cpp"), str(SOURCE / "FrameSource.cpp"),
        str(SOURCE / "JpegEncoder.cpp"), "-Wl,-z,defs", "-ldl", "-llog",
        str(libs / "libc++.so"), str(libs / "libjpeg.so"),
        "-o", str(output / "libguise_camera_isp.so"),
    ], check=True)
    subprocess.run([
        tool(bins / "clang"), *target, str(SOURCE / "Launcher.c"), "-ldl",
        "-o", str(output / "camera-service-probe-launcher"),
    ], check=True)
    (output / "run-k50.sh").write_text(
        (SOURCE / "run-k50.sh").read_text(encoding="utf-8"), encoding="utf-8", newline="\n"
    )
    assets = output / "app-assets/root-camera"
    assets.mkdir(parents=True, exist_ok=True)
    for name in ("libguise_camera_diag.so", "libguise_camera_isp.so", "camera-service-probe-launcher"):
        shutil.copyfile(output / name, assets / name)
    (assets / "run-session.sh").write_text(
        (SOURCE / "run-session.sh").read_text(encoding="utf-8"), encoding="utf-8", newline="\n"
    )


if __name__ == "__main__":
    main()
