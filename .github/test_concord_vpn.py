"""Run the opt-in VPN test on an existing API 31+ emulator without Tabby or its test APK."""

import argparse
from contextlib import ExitStack
from pathlib import Path
import re
import socketserver
import subprocess
import threading


APP = "io.github.goooler.tabby"
APKS = Path("androidApp/build/outputs/apk")


class Fixture(socketserver.StreamRequestHandler):
    """Answer only the canary. Never forward to an external destination."""

    timeout = 5

    def handle(self):
        first = self.rfile.read(1)
        if first == b"\x05":
            methods = self.rfile.read(1)
            if not methods or 0 not in self.rfile.read(methods[0]):
                return
            self.wfile.write(b"\x05\x00")
            expected = b"\x05\x01\x00\x01\x0a\x00\x02\x02" + self.server.server_address[1].to_bytes(2, "big")
            if self.rfile.read(10) != expected:
                return
            self.wfile.write(b"\x05\x00\x00\x01" + bytes(6))
            first = self.rfile.read(1)
            route = b"PROXY"
        else:
            route = b"DIRECT"
        if first + self.rfile.readline(256) != b"GET /check HTTP/1.0\r\n":
            return
        if self.rfile.readline(256) != b"\r\n":
            return
        self.server.routes.append(route)
        self.wfile.write(b"HTTP/1.0 200 OK\r\nConnection: close\r\n\r\n" + route)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="Emulator serial from adb devices, e.g. emulator-5554")
    serial = parser.parse_args().serial

    def adb(*args):
        return subprocess.check_output(["adb", "-s", serial, *args], text=True, timeout=120).strip()

    if not re.fullmatch(r"emulator-\d+", serial) or adb("shell", "getprop", "ro.kernel.qemu") != "1":
        raise SystemExit("An Android emulator is required")
    if int(adb("shell", "getprop", "ro.build.version.sdk")) < 31:
        raise SystemExit("Use API 31 or newer")
    installed = adb("shell", "pm", "list", "packages", "-u").splitlines()
    if any(f"package:{pkg}" in installed for pkg in (APP, APP + ".test")):
        raise SystemExit("Tabby or its test APK is already present. Stopping to preserve app data.")
    app, = (APKS / "debug").glob("*-universal-debug.apk")
    test, = (APKS / "androidTest/debug").glob("*.apk")
    with ExitStack() as stack:
        for apk, package in ((app, APP), (test, APP + ".test")):
            adb("install", "--no-incremental", "-t", "-g", str(apk))
            stack.callback(adb, "uninstall", package)
        adb("shell", "appops", "set", APP, "ACTIVATE_VPN", "allow")
        server = stack.enter_context(socketserver.ThreadingTCPServer(("127.0.0.1", 0), Fixture))
        server.routes = []
        threading.Thread(target=server.serve_forever, daemon=True).start()
        stack.callback(server.shutdown)
        port = str(server.server_address[1])
        proxy = adb("reverse", "tcp:0", f"tcp:{port}")
        stack.callback(adb, "reverse", "--remove", f"tcp:{proxy}")
        result = adb(
            "shell", "am", "instrument", "-w",
            "-e", "class", "com.github.kr328.clash.app.VpnIntegrationTest",
            "-e", "fixturePort", port, "-e", "proxyPort", proxy,
            APP + ".test/androidx.test.runner.AndroidJUnitRunner",
        )
        print(result)
        expected = [b"DIRECT"] + [b"PROXY"] * 5 + [b"DIRECT", b"PROXY", b"DIRECT"]
        if "OK (1 test)" not in result or server.routes != expected:
            print("Observed routes:", server.routes)
            raise SystemExit("VPN integration test failed")


if __name__ == "__main__":
    main()
