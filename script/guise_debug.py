"""Call the Guise Debug API through a connected USB or wireless ADB device."""

import argparse
import base64
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
from pathlib import Path


AUTHORITY = "io.github.lecheeel.guise.debug.api"
APP_ACTIONS = ("apps.launch", "apps.restart", "apps.stop", "apps.details", "apps.clear-data")
PACKAGE_METHODS = ("apps.get", "profiles.get", "profiles.put", "profiles.clear", "profiles.retry", "settings.effective",
                   "scope.request", "camera.target", "camera.request-scope", "camera.release-scope", *APP_ACTIONS)
LIST_METHODS = ("apps.list", "profiles.list", "profiles.options", "scope.list")
SETTINGS_METHODS = ("settings.get", "settings.profile.put", "settings.scope.put", "device.get", "device.put", "device.scopes")
RELOAD_PID_METHODS = ("reload.request", "reload.inspect")
RELOAD_METHODS = ("reload.targets", *RELOAD_PID_METHODS)
REPLAY_METHODS = ("replay.get", "replay.start", "replay.stop")
CAMERA_MEDIA_METHODS = ("camera.image", "camera.video")
CAMERA_METHODS = ("camera.get", "camera.start", "camera.stop", "camera.pattern", "camera.clear-target", "camera.outputs",
                  *CAMERA_MEDIA_METHODS)


def find_adb():
    if adb := shutil.which("adb"):
        return adb
    executable = "adb.exe" if os.name == "nt" else "adb"
    roots = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT")]
    if os.name == "nt" and (local := os.environ.get("LOCALAPPDATA")):
        roots.append(Path(local) / "Android" / "Sdk")
    for root in filter(None, roots):
        candidate = Path(root) / "platform-tools" / executable
        if candidate.is_file():
            return str(candidate)
    return "adb"


def adb_shell(adb, serial, *arguments):
    command = [adb]
    if serial:
        command += ["-s", serial]
    result = subprocess.run([*command, "shell", shlex.join(arguments)], capture_output=True,
                            encoding="utf-8", errors="replace", timeout=60)
    if result.returncode:
        raise ValueError(result.stderr.strip() or result.stdout.strip() or f"ADB exit code {result.returncode}")
    return result


def call(adb, serial, user, request, *, root=False):
    if request["method"] in APP_ACTIONS:
        return app_action(adb, serial, user, request["method"], request.get("packageName"), root)

    payload = json.dumps(request, ensure_ascii=False, separators=(",", ":")).encode()
    if len(payload) > 16_000:
        raise ValueError("Debug request exceeds 16,000 UTF-8 bytes")
    result = adb_shell(adb, serial, "content", "call", "--user", str(user), "--uri", f"content://{AUTHORITY}",
                       "--method", "api", "--arg", base64.b64encode(payload).decode("ascii"))
    match = re.search(r"\bjson=([A-Za-z0-9+/]+={0,2})(?=\s*[,}\]])", result.stdout)
    if not match:
        raise ValueError(result.stderr.strip() or result.stdout.strip() or "Missing Debug API response")
    return json.loads(base64.b64decode(match[1], validate=True))


def app_action(adb, serial, user, method, package, root):
    if not package or not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)*", package):
        raise ValueError("A valid package name is required")
    android_user = ["--user", str(user)]
    if method in ("apps.launch", "apps.restart"):
        resolved = adb_shell(adb, serial, "cmd", "package", "resolve-activity", "--brief", "--components",
                             *android_user, "-a", "android.intent.action.MAIN",
                             "-c", "android.intent.category.LAUNCHER", "-p", package)
        component = resolved.stdout.strip()
        if not re.fullmatch(re.escape(package) + r"/[A-Za-z0-9_.$]+", component):
            raise ValueError("Package has no launcher activity for this Android user")
        intent = ["-n", component]
    elif method == "apps.details":
        intent = ["-a", "android.settings.APPLICATION_DETAILS_SETTINGS", "-d", f"package:{package}"]

    if method in ("apps.stop", "apps.details"):
        installed = adb_shell(adb, serial, "pm", "path", *android_user, package)
        if not any(line.startswith("package:") for line in installed.stdout.splitlines()):
            raise ValueError("Package is not installed for this Android user")
    if method in ("apps.stop", "apps.restart"):
        adb_shell(adb, serial, "am", "force-stop", *android_user, package)
    if method == "apps.clear-data":
        clear = ["pm", "clear", *android_user, package]
        if root:
            clear = ["su", "-c", shlex.join(clear)]
        cleared = adb_shell(adb, serial, *clear)
        if cleared.stdout.strip() != "Success":
            raise ValueError(cleared.stderr.strip() or cleared.stdout.strip() or "Could not clear app data")
    if method in ("apps.launch", "apps.restart", "apps.details"):
        started = adb_shell(adb, serial, "am", "start", "-W", *android_user, *intent)
        if "Status: ok" not in started.stdout:
            raise ValueError(started.stderr.strip() or started.stdout.strip() or "Could not start activity")
    return {"ok": True, "result": {"packageName": package, "method": method}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default=find_adb(), help="path to adb (auto-detected by default)")
    parser.add_argument("-s", "--serial", help="USB serial or wireless IP:port from adb devices")
    parser.add_argument("--user", type=int, default=0, help="Android user ID (default: 0)")
    parser.add_argument("--root", action="store_true", help="run apps.clear-data via su on a rooted test device")
    parser.add_argument("method", choices=(
        "status", "framework.diagnostics", "framework.work", *PACKAGE_METHODS, *LIST_METHODS,
        *SETTINGS_METHODS, *RELOAD_METHODS, *REPLAY_METHODS, *CAMERA_METHODS,
    ))
    parser.add_argument("package", nargs="?", help="target Android package name")
    parser.add_argument("--profile", type=Path, help="UTF-8 JSON file for profiles.put or settings.profile.put")
    parser.add_argument("--scope", type=Path, help="UTF-8 JSON scope file for settings.scope.put")
    parser.add_argument("--device", type=Path, help="UTF-8 JSON device profile file for device.put")
    parser.add_argument("--kind", help="app list filter or profile option type")
    parser.add_argument("--query", help="app label or package substring for apps.list")
    parser.add_argument("--offset", type=int, help="list offset (default: 0)")
    parser.add_argument("--limit", type=int, help="list page size (default: 50, max: 100)")
    parser.add_argument("--pid", type=int, help="running Guise target process from reload.targets")
    parser.add_argument("--record", help="saved environment record ID for replay.start or replay.stop")
    parser.add_argument("--media", help="filename in the Debug app cache/camera-debug directory")
    args = parser.parse_args()
    if args.root and args.method != "apps.clear-data":
        parser.error("--root applies to apps.clear-data")
    if (args.method in PACKAGE_METHODS) != bool(args.package):
        parser.error(f"Specify a package only for {', '.join(PACKAGE_METHODS)}")
    if (args.method in ("profiles.put", "settings.profile.put")) != bool(args.profile):
        parser.error("Specify --profile for profiles.put or settings.profile.put")
    if (args.method == "settings.scope.put") != bool(args.scope):
        parser.error("Specify --scope for settings.scope.put")
    if (args.method == "device.put") != bool(args.device):
        parser.error("Specify --device for device.put")
    if (args.method in RELOAD_PID_METHODS) != (args.pid is not None) or (args.pid is not None and args.pid <= 0):
        parser.error("Specify a positive --pid for reload.request or reload.inspect")
    if (args.method in ("replay.start", "replay.stop")) != bool(args.record):
        parser.error("Specify --record for replay.start or replay.stop")
    if (args.method in CAMERA_MEDIA_METHODS) != bool(args.media):
        parser.error("Specify --media for camera.image or camera.video")
    if args.kind is not None and args.method not in ("apps.list", "profiles.options"):
        parser.error("--kind applies to apps.list and profiles.options")
    if args.method == "profiles.options" and args.kind is None:
        parser.error("Specify --kind for profiles.options")
    if args.query is not None and args.method != "apps.list":
        parser.error("--query applies to apps.list")
    if (args.offset is not None or args.limit is not None) and args.method not in LIST_METHODS:
        parser.error("--offset and --limit apply to list methods")

    request = {"method": args.method}
    for key, value in (("packageName", args.package), ("pid", args.pid), ("recordId", args.record), ("mediaName", args.media),
                       ("kind", args.kind), ("query", args.query),
                       ("offset", args.offset), ("limit", args.limit)):
        if value is not None:
            request[key] = value
    try:
        if args.profile:
            request["profile"] = json.loads(args.profile.read_text(encoding="utf-8-sig"))
        if args.scope:
            request["scope"] = json.loads(args.scope.read_text(encoding="utf-8-sig"))
        if args.device:
            request["device"] = json.loads(args.device.read_text(encoding="utf-8-sig"))
        response = call(args.adb, args.serial, args.user, request, root=args.root)
    except (OSError, subprocess.TimeoutExpired, ValueError) as error:
        print(f"Guise Debug: {error}", file=sys.stderr)
        return 1
    print(json.dumps(response, ensure_ascii=False, indent=2))
    if args.method in RELOAD_PID_METHODS and response["ok"]:
        result = response["result"]
        return 0 if result["status"] == "SUCCEEDED" and (args.method == "reload.request" or result.get("installation") is not None) else 1
    return 0 if response["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
