"""Verify the signed arm64 APK and prepare the GitHub Release assets."""

import argparse
import hashlib
import json
import re
import shutil
import ssl
import struct
import subprocess
import zipfile
from pathlib import Path

from verify_module_apk import verify


ABI = "arm64-v8a"
PACKAGE_NAME = "io.github.lecheeel.guise"


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def properties(path):
    return dict(line.split("=", 1) for line in path.read_text().splitlines()
                if line and not line.startswith("#") and "=" in line)


def tool(directory, name):
    for suffix in ("", ".exe", ".bat"):
        candidate = directory / (name + suffix)
        if candidate.is_file():
            return str(candidate)
    raise FileNotFoundError(name)


def inspect_apk(path, version, code, fingerprint, tools):
    verify(path, variant="release")
    signature = subprocess.check_output([
        tool(tools, "apksigner"), "verify", "--verbose", "--print-certs", str(path)
    ], text=True)
    certificates = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)", signature)
    require([value.lower() for value in certificates] == [fingerprint], "Unexpected signing certificate")
    for scheme in ("v2", "v3"):
        require(re.search(rf"Verified using {scheme} scheme.*: true", signature), f"Missing {scheme} signature")
    subprocess.run([tool(tools, "zipalign"), "-c", "-P", "16", "4", str(path)], check=True)
    badging = subprocess.check_output([tool(tools, "aapt2"), "dump", "badging", str(path)], text=True)
    require(f"package: name='{PACKAGE_NAME}'" in badging, "Unexpected application ID")
    require(f"versionName='{version}'" in badging and f"versionCode='{code}'" in badging, "Version mismatch")
    require(re.search(r"(?:minSdkVersion|sdkVersion):'26'", badging), "Unexpected minimum SDK")
    require("targetSdkVersion:'37'" in badging, "Unexpected target SDK")
    require("application-debuggable" not in badging, "Debuggable APK cannot be published")
    with zipfile.ZipFile(path) as apk:
        natives = [name for name in apk.namelist() if name.startswith("lib/") and name.endswith(".so")]
        require(natives and {name.split('/')[1] for name in natives} == {ABI}, "APK contains the wrong ABI")
        for name in natives:
            elf = apk.read(name)
            require(elf[:4] == b"\x7fELF" and elf[5] == 1, "Invalid native library")
            require(elf[4] == 2 and struct.unpack_from("<H", elf, 18)[0] == 183, "Expected an AArch64 ELF library")
        dex_bytes = sum(info.file_size for info in apk.infolist() if info.filename.endswith(".dex"))
    return {"abi": ABI, "bytes": path.stat().st_size, "dex_bytes": dex_bytes,
            "sha256": hashlib.sha256(path.read_bytes()).hexdigest(), "certificate_sha256": fingerprint}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--certificate", type=Path, required=True)
    parser.add_argument("--output", type=Path, default=Path("build/release"))
    args = parser.parse_args()
    version_properties = properties(Path("app/version.properties"))
    version, code = version_properties["version.name"], version_properties["version.code"]
    require(re.fullmatch(r"\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?", version), "Invalid release version")
    fingerprint = Path(".github/release-signing-certificate.sha256").read_text().strip().lower()
    require(re.fullmatch(r"[0-9a-f]{64}", fingerprint), "Invalid expected certificate fingerprint")
    mapping = Path("app/build/outputs/mapping/release/mapping.txt")
    require(mapping.is_file() and " -> " in mapping.read_text(), "R8 mapping missing; refuse unoptimized release")
    source = Path("app/build/outputs/apk/release")
    metadata = json.loads((source / "output-metadata.json").read_text())
    require(len(metadata["elements"]) == 1, "Expected one arm64-v8a APK")
    element = metadata["elements"][0]
    filters = element["filters"]
    require(len(filters) == 1 and filters[0]["filterType"] == "ABI" and filters[0]["value"] == ABI,
            "Expected a standalone arm64-v8a APK")
    path = source / element["outputFile"]
    require(list(source.glob("*.apk")) == [path], "Unexpected APKs in release output")
    report = inspect_apk(path, version, code, fingerprint, args.build_tools)
    report["file"] = f"Guise-{version}-{ABI}.apk"
    args.output.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(path, args.output / report["file"])
    certificate = args.certificate.read_text()
    require("-----BEGIN CERTIFICATE-----" in certificate and "PRIVATE KEY" not in certificate, "Invalid public certificate")
    require(hashlib.sha256(ssl.PEM_cert_to_DER_cert(certificate)).hexdigest() == fingerprint,
            "Public certificate does not match APK signer")
    shutil.copyfile(args.certificate, args.output / "signing-certificate.pem")
    (args.output / "release-manifest.json").write_text(json.dumps({
        "version": version, "version_code": int(code), "package_name": PACKAGE_NAME, "certificate_sha256": fingerprint,
        "r8": True, "resource_shrinking": True, "apks": [report],
    }, indent=2) + "\n")
    (args.output / "SHA256SUMS.txt").write_text("".join(
        f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}\n"
        for path in (args.output / name for name in (report["file"], "release-manifest.json", "signing-certificate.pem"))
    ))
    notes = f"""Guise {version}

### 下载

`{report['file']}`，{report['bytes'] / 1024 / 1024:.2f} MiB，适用于 arm64-v8a 设备。

### 变化

- 使用 libxposed API 102 管理作用域和热重载。设备级参数在适用的系统服务中生效。
- 支持环境记录导入与回放、虚拟相机、配置备份和批量应用模板。
- 改进预测性返回、应用列表和框架诊断。界面提供简体中文、英语和日语。
- 使用 R8 优化、混淆和资源压缩。APK 使用 v2/v3 签名，附公钥证书与 SHA-256 校验文件。

### 使用要求

- APK 最低支持 Android 8.0。框架需支持 libxposed API 102 和远程配置，且可能有更高的系统版本要求。
- 首次在框架里批准作用域后，重启对应进程以加载模块。已加载模块的进程支持热重载。
- 正式包名为 `io.github.lecheeel.guise`。使用旧包名的版本会以独立应用保留在设备上，配置也保留在原应用中。

签名证书 SHA-256：`{fingerprint}`
"""
    (args.output / "RELEASE_NOTES.md").write_text(notes, encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
