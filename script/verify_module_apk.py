"""Check module packaging without installing or executing the APK.

Usage: python script/verify_module_apk.py path/to/app.apk
"""

import argparse
import re
import struct
import zipfile
from pathlib import Path


def uleb(data, offset):
    value = shift = 0
    while True:
        byte = data[offset]
        offset += 1
        value |= (byte & 0x7F) << shift
        if byte < 0x80:
            return value, offset
        shift += 7


def dex_classes(data):
    """Read class definitions, superclasses, and declared method names."""
    def pair(offset):
        return struct.unpack_from("<II", data, offset)

    count, offset = pair(56)
    strings = []
    for index in range(count):
        string_offset = struct.unpack_from("<I", data, offset + 4 * index)[0]
        _, string_offset = uleb(data, string_offset)
        end = data.index(b"\0", string_offset)
        strings.append(data[string_offset:end].decode("utf-8", errors="replace"))
    count, offset = pair(64)
    types = [strings[struct.unpack_from("<I", data, offset + 4 * i)[0]] for i in range(count)]
    count, offset = pair(88)
    methods = [strings[struct.unpack_from("<I", data, offset + 8 * i + 4)[0]] for i in range(count)]
    count, offset = pair(96)
    for index in range(count):
        class_index, _, super_index, _, _, _, class_data, _ = struct.unpack_from("<8I", data, offset + 32 * index)
        names = []
        if class_data:
            sizes = []
            for _ in range(4):
                value, class_data = uleb(data, class_data)
                sizes.append(value)
            for _ in range(sizes[0] + sizes[1]):
                _, class_data = uleb(data, class_data)
                _, class_data = uleb(data, class_data)
            for size in sizes[2:]:
                method_index = 0
                for _ in range(size):
                    delta, class_data = uleb(data, class_data)
                    method_index += delta
                    _, class_data = uleb(data, class_data)
                    _, class_data = uleb(data, class_data)
                    names.append(methods[method_index])
        yield types[class_index], (None if super_index == 0xFFFFFFFF else types[super_index]), names


DEBUG_CLASS_PREFIX = "Lio/github/lecheeel/guise/debug/"
DEBUG_PROVIDER_CLASS = DEBUG_CLASS_PREFIX + "DebugProvider;"
DEBUG_AUTHORITY = "io.github.lecheeel.guise.debug.api"
DEBUG_MARKER = b"Guise Debug API requires ADB shell or root"
LEGACY_TYPES = ("Lde/robv/android/xposed/", "Lcom/highcapable/yukihookapi/", "Lio/github/houvven/lservice/")
LEGACY_MANIFEST_NAMES = ("xposedmodule", "xposedminversion", "xposeddescription", "xposedscope")


def manifest_has(manifest, value):
    return any(value.encode(encoding) in manifest for encoding in ("utf-8", "utf-16le"))


def verify(path, variant=None):
    with zipfile.ZipFile(path) as apk:
        manifest = apk.read("AndroidManifest.xml")
        names = apk.namelist()
        entries = apk.read("META-INF/xposed/java_init.list").decode().splitlines()
        assert len(entries) == 1 and re.fullmatch(r"[\w$]+(?:\.[\w$]+)*", entries[0]), entries
        properties = dict(line.split("=", 1) for line in apk.read("META-INF/xposed/module.prop").decode().splitlines() if "=" in line)
        assert properties["minApiVersion"] == properties["targetApiVersion"] == "102"
        assert properties["staticScope"] == "false"
        assert properties["autoHotReload"] == "true"
        classes = {}
        has_debug_marker = False
        for name in names:
            if name.startswith("classes") and name.endswith(".dex"):
                dex = apk.read(name)
                assert not any(prefix.encode() in dex for prefix in LEGACY_TYPES), "Legacy Xposed reference in DEX"
                classes.update((name, (parent, methods)) for name, parent, methods in dex_classes(dex))
                has_debug_marker |= DEBUG_MARKER in dex
        descriptor = "L" + entries[0].replace(".", "/") + ";"
        entry = classes[descriptor]
        assert entry[0] == "Lio/github/libxposed/api/XposedModule;", entry
        assert {"<init>", "onPackageReady", "onHotReloading", "onHotReloaded"}.issubset(entry[1]), entry
        assert not any(name.startswith("Lio/github/libxposed/api/") for name in classes), "Framework API was bundled"
        assert not any(manifest_has(manifest, name) for name in LEGACY_MANIFEST_NAMES), "Legacy module manifest metadata"
        assert "assets/xposed_init" not in names, "Legacy Xposed entry list"
        assert not any("manager.apk" in name or "mmkv" in name.lower() for name in names)
        if variant:
            has_debug_authority = manifest_has(manifest, DEBUG_AUTHORITY)
            if variant == "debug":
                assert has_debug_authority and DEBUG_PROVIDER_CLASS in classes, "Debug API provider is missing"
                assert has_debug_marker, "Debug caller check is missing"
            else:
                assert not has_debug_authority, "Debug API authority must be excluded from Release"
                assert not has_debug_marker and not any(name.startswith(DEBUG_CLASS_PREFIX) for name in classes), \
                    "Debug API classes must be excluded from Release"
                assert manifest_has(manifest, "androidx.profileinstaller.ProfileInstallerInitializer"), \
                    "ProfileInstaller initialization is missing"
                for name, magic in (("baseline.prof", b"pro\0"), ("baseline.profm", b"prm\0")):
                    asset = apk.getinfo(f"assets/dexopt/{name}")
                    assert asset.compress_type == zipfile.ZIP_STORED, f"{name} must be stored for ProfileInstaller"
                    with apk.open(asset) as profile:
                        assert profile.read(len(magic)) == magic, f"Invalid {name}"
                print(f"PASS {path}: ART profile, metadata and ProfileInstaller are bundled")
            print(f"PASS {path}: Debug API packaging matches {variant}")
        print(f"PASS {path}: API 102 entry {entries[0]}, constructor/callback retained, framework API excluded, legacy bridge absent")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--variant", choices=("debug", "release"), help="check Debug API isolation")
    parser.add_argument("apk", type=Path, nargs="+")
    args = parser.parse_args()
    for path in args.apk:
        verify(path, variant=args.variant)
