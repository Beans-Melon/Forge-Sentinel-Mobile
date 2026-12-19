#!/usr/bin/env python3
"""Drive the real updater UI and Android installer from outside the app process."""
import argparse
from hashlib import sha1, sha256
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import subprocess
import threading
import time
from xml.etree import ElementTree as ET
from zipfile import ZipFile

PACKAGE = "com.codelinecore.forgesentinel"
SMOKE_PACKAGE = PACKAGE + ".smoke"
REPOSITORY = "Beans-Melon/Forge-Sentinel-Mobile"
BOOKMARK = "https://example.test/fs-smoke-bookmark"
SETTING = "Auto-start on device boot"
PORT = 8765
BROWSER_PAGE = b"""<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{margin:0;min-height:600vh} #header{position:fixed;top:0;left:0;right:0;
background:white;color:black;padding:8px} main{padding-top:60px}</style>
<div id="header">FS viewport test header</div><main>Scroll to check panel auto-hide.</main>"""


def command(*args, timeout=30):
    return subprocess.check_output(args, stderr=subprocess.STDOUT, text=True, timeout=timeout)


def adb(*args, timeout=30):
    return command("adb", *args, timeout=timeout)


def wait_for(label, probe, seconds=45):
    deadline = time.monotonic() + seconds
    error = None
    while time.monotonic() < deadline:
        try:
            value = probe()
            if value:
                return value
        except (ET.ParseError, subprocess.CalledProcessError, subprocess.TimeoutExpired) as exc:
            error = exc
        time.sleep(0.5)
    raise AssertionError(f"Timed out waiting for {label}: {error or 'not visible'}")


def hierarchy():
    out = adb("shell", "uiautomator", "dump", "/sdcard/fs-smoke-ui.xml", timeout=15)
    if "dumped to" not in out:
        raise ET.ParseError(out)
    return ET.fromstring(adb("shell", "cat", "/sdcard/fs-smoke-ui.xml", timeout=6))


def find(label, *, exact=True, package=None):
    for node in hierarchy().iter("node"):
        text = node.get("text", "")
        match = text.casefold() == label.casefold() if exact else label.casefold() in text.casefold()
        if match and (package is None or node.get("package") == package):
            return node
    return None


def tap(node):
    bounds = [int(n) for n in re.findall(r"\d+", node.attrib["bounds"])]
    assert len(bounds) == 4 and bounds[2] > bounds[0] and bounds[3] > bounds[1], node.attrib
    x1, y1, x2, y2 = bounds
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def scroll():
    dimensions = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    width, height = map(int, dimensions[-1])
    adb("shell", "input", "swipe", str(width // 2), str(height * 4 // 5),
        str(width // 2), str(height // 3), "400")


def locate(label, *, exact=True, swipe=False, package=None):
    remaining = 5

    def probe():
        nonlocal remaining
        node = find(label, exact=exact, package=package)
        if node is not None:
            return node.attrib
        if swipe and remaining:
            remaining -= 1
            scroll()
        return None

    node = wait_for(label, probe, seconds=40)
    return ET.Element("node", node)


def click(label, **kwargs):
    tap(locate(label, **kwargs))


def reveal(header, label):
    """Expand a collapsed Overview drawer (v0.54+) until label is tappable."""
    def visible():
        node = find(label)
        if node is None:
            return None
        bounds = [int(n) for n in re.findall(r"\d+", node.attrib.get("bounds", ""))]
        return node if len(bounds) == 4 and bounds[2] > bounds[0] and bounds[3] > bounds[1] else None

    if visible() is None:
        click(header, exact=False, swipe=True)
    return locate(label, swipe=True)


def version(package):
    result = adb("shell", "dumpsys", "package", package)
    code = re.search(r"\bversionCode=(\d+)", result)
    name = re.search(r"\bversionName=([^\s]+)", result)
    return (int(code[1]), name[1]) if code and name else None


def start(package):
    adb("shell", "am", "force-stop", package)
    out = adb("shell", "am", "start", "-W", "-n", f"{package}/{PACKAGE}.MainActivity")
    assert "Status: ok" in out and "Error:" not in out, out


def overview(package, name):
    start(package)

    def opened():
        nodes = list(hierarchy().iter("node"))
        # A sideloaded update can show Android's restricted-SMS notice on launch.
        # Acknowledge the denial without granting SMS access.
        if any("permissioncontroller" in node.get("package", "")
               and node.get("text", "").casefold() == "app was denied access to sms"
               for node in nodes):
            for node in nodes:
                if ("permissioncontroller" in node.get("package", "")
                        and node.get("resource-id") == "android:id/button1"
                        and node.get("text", "").casefold() == "ok"):
                    tap(node)
                    print("Acknowledged Android's restricted-SMS denial.", flush=True)
                    return False
        for node in nodes:
            label = node.get("text", "")
            if (label.casefold() == "done" and node.get("resource-id") == "android:id/button1"
                    and node.get("package") == package
                    and any(item.get("text") == "What’s New?" for item in nodes)):
                tap(node)
                return False
            if label.casefold() == "skip for now" or (
                "permissioncontroller" in node.get("package", "")
                and label.casefold() in ("don't allow", "don’t allow")
            ):
                tap(node)
                return False
            if "MOBILE CONSOLE" in label and f"V{name}" in label.upper():
                return True
        return False

    wait_for(f"main screen v{name}", opened)


def apk_info(apk, build_tools):
    out = command(str(build_tools / "aapt2"), "dump", "badging", str(apk))
    info = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", out, re.M)
    minimum = re.search(r"^minSdkVersion:'(\d+)'|^sdkVersion:'(\d+)'", out, re.M)
    assert info and minimum, f"Missing APK metadata for {apk}"
    with ZipFile(apk) as archive:
        abis = sorted({n.split("/")[1] for n in archive.namelist()
                       if n.startswith("lib/") and n.endswith(".so")})
    cert = command(str(build_tools / "apksigner"), "verify", "--print-certs", str(apk))
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]+)$", cert, re.M)
    assert len(signers) == 1, f"Expected one verified signer in {apk}"
    return info[1], int(info[2]), info[3], int(minimum[1] or minimum[2]), abis, signers[0]


def check_pair(previous, candidate, package, build_tools):
    a, b = (apk_info(p, build_tools) for p in (previous, candidate))
    api = int(adb("shell", "getprop", "ro.build.version.sdk").strip())
    abis = set(adb("shell", "getprop", "ro.product.cpu.abilist").strip().split(","))
    for info in (a, b):
        assert info[0] == package and info[3] <= api and (not info[4] or abis.intersection(info[4])), info
    assert a[1] < b[1] and a[5] == b[5], "Version code or certificate continuity failed"
    return a, b


def install(apk, *, replace=False):
    args = ("install", "-r", str(apk)) if replace else ("install", str(apk))
    out = adb(*args, timeout=65)
    assert "Success" in out, out


TORRENT_FILE = "fs-torrent-smoke.bin"
TORRENT_PAYLOAD = bytes(range(256)) * 1024


def torrent_metadata():
    def string(value):
        return str(len(value)).encode() + b":" + value

    size = 16 * 1024
    hashes = b"".join(sha1(TORRENT_PAYLOAD[start:start + size]).digest()
                      for start in range(0, len(TORRENT_PAYLOAD), size))
    info = (b"d6:lengthi" + str(len(TORRENT_PAYLOAD)).encode()
            + b"e4:name" + string(TORRENT_FILE.encode())
            + b"12:piece lengthi16384e6:pieces" + string(hashes) + b"7:privatei1ee")
    return b"d4:info" + info + b"8:url-list" + string(
        f"http://127.0.0.1:{PORT}/{TORRENT_FILE}".encode()) + b"e"


class Fixture:
    def __init__(self, apk, candidate_version):
        self.apk = apk.read_bytes()
        self.path = f"/{REPOSITORY}/releases/download/v{candidate_version}/Forge-Sentinel-Mobile-v{candidate_version}-release.apk"
        self.api = f"/repos/{REPOSITORY}/releases/latest"
        self.requests = []
        self.metadata = json.dumps({
            "tag_name": f"v{candidate_version}", "draft": False, "prerelease": False,
            "assets": [{"id": 1, "name": self.path.split("/")[-1], "size": len(self.apk),
                        "digest": "sha256:" + sha256(self.apk).hexdigest(),
                        "browser_download_url": f"http://localhost:{PORT}" + self.path}]
        }).encode()
        fixture = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                if self.path == "/" + TORRENT_FILE:
                    self.serve_torrent_payload()
                    return
                if self.path == "/crash-regression.torrent":
                    payload, mime = torrent_metadata(), "application/x-bittorrent"
                elif self.path == fixture.api:
                    payload, mime = fixture.metadata, "application/json"
                elif self.path == fixture.path:
                    payload, mime = fixture.apk, "application/vnd.android.package-archive"
                elif self.path == "/browser-viewport":
                    payload, mime = BROWSER_PAGE, "text/html; charset=utf-8"
                else:
                    self.send_error(404)
                    return
                self.send_response(200)
                self.send_header("Content-Type", mime)
                self.send_header("Content-Length", str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)
                fixture.requests.append(self.path)

            def serve_torrent_payload(self):
                length = len(TORRENT_PAYLOAD)
                start, end = 0, length - 1
                range_header = self.headers.get("Range")
                if range_header is not None:
                    match = re.fullmatch(r"bytes=(\d+)-(\d*)", range_header)
                    if match is None:
                        self.send_error(416)
                        return
                    start, end = int(match[1]), min(int(match[2] or end), end)
                    if start > end:
                        self.send_error(416)
                        return
                self.send_response(206 if range_header is not None else 200)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Content-Length", str(end - start + 1))
                self.send_header("Accept-Ranges", "bytes")
                if range_header is not None:
                    self.send_header("Content-Range", f"bytes {start}-{end}/{length}")
                self.end_headers()
                self.wfile.write(TORRENT_PAYLOAD[start:end + 1])
                fixture.requests.append(self.path)

            def log_message(self, *_):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)

    def __enter__(self):
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        return self

    def __exit__(self, *_):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=5)


def assert_bookmark():
    click("FS Browser", exact=False, swipe=True)
    click("Saved bookmarks")
    locate(BOOKMARK)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")


def browser_viewport_smoke(candidate, candidate_version):
    def bounds(node):
        return tuple(map(int, re.findall(r"\d+", node.attrib["bounds"])))

    def viewport():
        nodes = list(hierarchy().iter("node"))
        web = next((n for n in nodes if n.get("class") == "android.webkit.WebView"), None)
        header = next((n for n in nodes if n.get("text") == "FS viewport test header"), None)
        address = next((n for n in nodes if n.get("class") == "android.widget.EditText"), None)
        if web is None or header is None:
            return None
        web_bounds = bounds(web)
        if bounds(header)[1] < web_bounds[1]:
            return None
        return web_bounds, bounds(address) if address is not None else None

    def fully_visible():
        result = viewport()
        if result and result[1] is not None and result[0][1] >= result[1][3]:
            return result[0]
        return None

    def swipe(page, start, end):
        x = (page[0] + page[2]) // 2
        top, height = page[1], page[3] - page[1]
        adb("shell", "input", "swipe", str(x), str(top + int(height * start)),
            str(x), str(top + int(height * end)), "700")

    def dump(stage, fixture=None):
        print(f"DIAG viewport failure at {stage}", flush=True)
        if fixture is not None:
            print(f"DIAG fixture requests: {fixture.requests}", flush=True)
        try:
            for node in hierarchy().iter("node"):
                text = node.get("text", "")
                if text or node.get("class") in ("android.webkit.WebView", "android.widget.EditText"):
                    print(f"DIAG node class={node.get('class')} text={text!r} "
                          f"bounds={node.get('bounds')} package={node.get('package')}", flush=True)
        except Exception as exc:
            print(f"DIAG hierarchy dump failed: {exc}", flush=True)

    click("Tools", package=SMOKE_PACKAGE)
    click("FS Browser", exact=False, swipe=True, package=SMOKE_PACKAGE)
    with Fixture(candidate, candidate_version) as fixture:
        adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")
        try:
            def address_input():
                return next((n.attrib for n in hierarchy().iter("node")
                             if n.get("class") == "android.widget.EditText"), None)

            shown = None
            for nav_attempt in range(2):
                tap(ET.Element("node", wait_for("FS Browser address", address_input, seconds=20)))
                adb("shell", "input", "text", f"http://localhost:{PORT}/browser-viewport")
                adb("shell", "input", "keyevent", "KEYCODE_BACK")
                click("Go", package=SMOKE_PACKAGE)
                try:
                    shown = wait_for("fixed webpage header below visible browser panel",
                                     fully_visible, seconds=25)
                    break
                except AssertionError:
                    dump(f"initial header, nav attempt {nav_attempt + 1}", fixture)
                    if nav_attempt == 1:
                        raise
                    overview(SMOKE_PACKAGE, candidate_version)
                    click("Tools", package=SMOKE_PACKAGE)
                    click("FS Browser", exact=False, swipe=True, package=SMOKE_PACKAGE)

            def hidden():
                result = viewport()
                if result and result[1] is None and result[0][1] < shown[1] and result[0][3] == shown[3]:
                    return result[0]
                return None

            # Synthetic swipes are flaky in the emulator (run #85 hid the panel but
            # would not return it; run #86 would not hide it). Retry both gestures.
            expanded = None
            for attempt in range(4):
                swipe(shown, 0.78, 0.38)
                try:
                    expanded = wait_for("browser viewport expands when scrolling down",
                                        hidden, seconds=8)
                    break
                except AssertionError:
                    if attempt == 3:
                        dump("panel hide", fixture)
                        raise
            # A single synthetic swipe can be swallowed by fling/animation timing in
            # the emulator, and exact bounds equality is brittle. Retry the scroll-up
            # gesture and assert the panel is back (address field visible, webpage
            # header below it, viewport shrunk from its expanded bounds).
            def returned():
                result = fully_visible()
                return result if result is not None and result[1] > expanded[1] else None

            for attempt in range(4):
                swipe(expanded, 0.35, 0.82)
                try:
                    wait_for("browser panel returns above webpage when scrolling up",
                             returned, seconds=10)
                    break
                except AssertionError:
                    if attempt == 3:
                        dump("panel return", fixture)
                        raise
        finally:
            adb("reverse", "--remove", f"tcp:{PORT}")


def torrent_file_smoke(candidate, candidate_version):
    overview(SMOKE_PACKAGE, candidate_version)
    click("Downloads", package=SMOKE_PACKAGE)
    with Fixture(candidate, candidate_version) as fixture:
        adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")
        try:
            click("Paste http(s):// or magnet: link", package=SMOKE_PACKAGE)
            adb("shell", "input", "text", f"http://localhost:{PORT}/crash-regression.torrent")
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            click("Start Download", package=SMOKE_PACKAGE)
            wait_for("torrent metadata request", lambda: "/crash-regression.torrent" in fixture.requests,
                     seconds=20)
            wait_for("torrent web-seed payload request", lambda: "/" + TORRENT_FILE in fixture.requests,
                     seconds=35)
            locate("Completed " + TORRENT_FILE, exact=False, package=SMOKE_PACKAGE)
        finally:
            adb("reverse", "--remove", f"tcp:{PORT}")


def update_smoke(previous, candidate, build_tools, report):
    old, new = check_pair(previous, candidate, SMOKE_PACKAGE, build_tools)
    assert version(SMOKE_PACKAGE) is None, "Smoke test requires a clean emulator"
    install(candidate)
    assert version(SMOKE_PACKAGE) == (new[1], new[2])
    overview(SMOKE_PACKAGE, new[2])
    report["clean_install"] = {"status": "passed", "version": new[2], "apk_abis": new[4]}
    print("PASS clean install and main screen.", flush=True)
    browser_viewport_smoke(candidate, new[2])
    report["browser_viewport"] = {"status": "passed"}
    print("PASS browser viewport, fixed page header, and scroll auto-hide.", flush=True)
    torrent_file_smoke(candidate, new[2])
    report["torrent_file"] = {"status": "passed"}
    print("PASS FS Download fetched a .torrent file, transferred its pieces, and saved the result.", flush=True)
    adb("uninstall", SMOKE_PACKAGE)
    install(previous)
    assert version(SMOKE_PACKAGE) == (old[1], old[2])
    overview(SMOKE_PACKAGE, old[2])

    setting = reveal("BACKGROUND MONITOR", SETTING)
    original = setting.attrib["checked"]
    tap(setting)
    changed = locate(SETTING).attrib["checked"]
    assert changed != original
    # Reset scroll position by recreating the activity, and verify the toggle is already durable.
    overview(SMOKE_PACKAGE, old[2])
    click("FS Browser", exact=False, swipe=True)
    address = wait_for("browser address input", lambda: next(
        (n.attrib for n in hierarchy().iter("node") if n.get("class") == "android.widget.EditText"), None))
    tap(ET.Element("node", address))
    adb("shell", "input", "text", BOOKMARK)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    click("Save bookmark")
    click("Saved bookmarks")
    locate(BOOKMARK)
    overview(SMOKE_PACKAGE, old[2])
    print("Seeded and verified the predecessor bookmark and setting.", flush=True)

    with Fixture(candidate, new[2]) as fixture:
        adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")
        try:
            # Grant the emulator's per-source install permission. The installer confirmation
            # is still required and is clicked through the Android UI below.
            adb("shell", "appops", "set", SMOKE_PACKAGE, "REQUEST_INSTALL_PACKAGES", "allow")
            tap(reveal("APP UPDATES", "Check for updates"))
            wait_for("GitHub-compatible metadata request", lambda: fixture.api in fixture.requests)
            assert fixture.path not in fixture.requests, "APK downloaded before Update was tapped"
            print("PASS Update button discovered candidate metadata.", flush=True)
            click(f"Update to v{new[2]}", exact=False)
            wait_for("candidate APK request", lambda: fixture.path in fixture.requests, 60)

            def installer():
                for node in hierarchy().iter("node"):
                    package = node.get("package", "")
                    label = node.get("text", "").casefold()
                    if "packageinstaller" in package and label in ("install", "update"):
                        return node.attrib
                return None

            tap(ET.Element("node", wait_for("Android package installer confirmation", installer, 65)))
            print("PASS Android installer confirmation was displayed and clicked.", flush=True)
            wait_for("installed candidate version", lambda: version(SMOKE_PACKAGE) == (new[1], new[2]), 75)
        finally:
            adb("reverse", "--remove", f"tcp:{PORT}")

    overview(SMOKE_PACKAGE, new[2])
    assert_bookmark()
    overview(SMOKE_PACKAGE, new[2])
    assert reveal("BACKGROUND MONITOR", SETTING).attrib["checked"] == changed, "Setting changed during update"
    print("PASS installed candidate retained the bookmark and setting.", flush=True)
    report["in_app_update"] = {"status": "passed", "previous": old[2], "candidate": new[2],
                               "bookmark_retained": True, "setting_retained": True,
                               "signing": "shared disposable runner debug key"}


def production_pair(previous, candidate, build_tools, report):
    if previous is None and candidate is None:
        report["release_adb_upgrade"] = {"status": "skipped", "reason": "No public release pair supplied"}
        return
    assert previous and candidate, "Provide both actual release APKs or neither"
    old, new = check_pair(previous, candidate, PACKAGE, build_tools)
    assert version(PACKAGE) is None, "Release compatibility check requires a clean emulator"
    install(previous)
    assert version(PACKAGE) == (old[1], old[2])
    install(candidate, replace=True)
    assert version(PACKAGE) == (new[1], new[2])
    report["release_adb_upgrade"] = {"status": "passed", "previous": old[2], "candidate": new[2],
                                    "apk_abis": new[4], "in_app_flow_tested": False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("previous", "candidate", "build-tools", "report"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--release-previous", type=Path)
    parser.add_argument("--release-candidate", type=Path)
    args = parser.parse_args()
    report = {}
    failure = None
    for name, check in (
        ("in_app_update", lambda: update_smoke(args.previous, args.candidate, args.build_tools, report)),
        ("release_adb_upgrade", lambda: production_pair(args.release_previous, args.release_candidate,
                                                        args.build_tools, report)),
    ):
        try:
            check()
        except Exception as exc:
            report[name] = {"status": "failed", "reason": f"{type(exc).__name__}: {exc}"}
            if failure is None:
                failure = exc
                # Capture the screen before the independent ADB compatibility check.
                args.report.parent.mkdir(parents=True, exist_ok=True)
                try:
                    with (args.report.parent / "failure.png").open("wb") as screenshot:
                        subprocess.run(("adb", "exec-out", "screencap", "-p"), stdout=screenshot,
                                       stderr=subprocess.DEVNULL, timeout=8, check=True)
                except (OSError, subprocess.SubprocessError):
                    pass
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2), flush=True)
    if failure is not None:
        raise failure


if __name__ == "__main__":
    main()
