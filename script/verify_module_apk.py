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


LEGACY_TYPES = ("Lde/robv/android/xposed/", "Lcom/highcapable/yukihookapi/", "Lio/github/houvven/lservice/")
LEGACY_MANIFEST_NAMES = ("xposedmodule", "xposedminversion", "xposeddescription", "xposedscope")


def manifest_has(manifest, value):
    return any(value.encode(encoding) in manifest for encoding in ("utf-8", "utf-16le"))


def verify(path):
    with zipfile.ZipFile(path) as apk:
        manifest = apk.read("AndroidManifest.xml")
        names = apk.namelist()
        entries = apk.read("META-INF/xposed/java_init.list").decode().splitlines()
        assert len(entries) == 1 and re.fullmatch(r"[\w$]+(?:\.[\w$]+)*", entries[0]), entries
        properties = dict(line.split("=", 1) for line in apk.read("META-INF/xposed/module.prop").decode().splitlines() if "=" in line)
        assert properties["minApiVersion"] == properties["targetApiVersion"] == "102"
        assert properties["staticScope"] == "false"
        assert properties["autoHotReload"] == "false"
        classes = {}
        for name in names:
            if name.startswith("classes") and name.endswith(".dex"):
                dex = apk.read(name)
                assert not any(prefix.encode() in dex for prefix in LEGACY_TYPES), "Legacy Xposed reference in DEX"
                classes.update((name, (parent, methods)) for name, parent, methods in dex_classes(dex))
        descriptor = "L" + entries[0].replace(".", "/") + ";"
        entry = classes[descriptor]
        assert entry[0] == "Lio/github/libxposed/api/XposedModule;", entry
        assert "<init>" in entry[1] and "onPackageReady" in entry[1], entry
        assert not any(name.startswith("Lio/github/libxposed/api/") for name in classes), "Framework API was bundled"
        assert not any(manifest_has(manifest, name) for name in LEGACY_MANIFEST_NAMES), "Legacy module manifest metadata"
        assert "assets/xposed_init" not in names, "Legacy Xposed entry list"
        assert not any("manager.apk" in name or "mmkv" in name.lower() for name in names)
        print(f"PASS {path}: API 102 entry {entries[0]}, constructor/callback retained, framework API excluded, legacy bridge absent")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, nargs="+")
    args = parser.parse_args()
    for path in args.apk:
        verify(path)
