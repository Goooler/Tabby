"""Check the packaged Release splits against the verified Concord binaries."""

from hashlib import sha256
import os
from pathlib import Path
import subprocess
from zipfile import ZipFile

# Upstream's Android CI budget applies to libconcord.so alone. The fork can
# exceed it, so report the difference without rejecting a verified artifact.
CORE_BUDGET = 40_000_000
LIBRARIES = ("libconcord.so", "libconcord_tsnet.so", "libconcord_jni.so")


def size_report(apk, package, abis):
    lines = [
        f"### {apk.name} ({apk.stat().st_size:,} bytes)",
        "",
        "| ABI | Library | ELF bytes | Compressed bytes |",
        "| --- | --- | ---: | ---: |",
    ]
    for abi in sorted(abis):
        raw = compressed = 0
        for name in LIBRARIES:
            entry = package.getinfo(f"lib/{abi}/{name}")
            raw += entry.file_size
            compressed += entry.compress_size
            lines.append(f"| {abi} | `{name}` | {entry.file_size:,} | {entry.compress_size:,} |")
            if name == "libconcord.so" and entry.file_size > CORE_BUDGET and len(abis) == 1:
                excess = entry.file_size - CORE_BUDGET
                print(
                    f"::warning::{abi} {name} exceeds the upstream "
                    f"{CORE_BUDGET:,}-byte budget by {excess:,} bytes"
                )
        lines.append(f"| {abi} | **Total** | **{raw:,}** | **{compressed:,}** |")
    return "\n".join(lines) + "\n"


def check_apk(apk, abis, tools):
    print(f"Checking {apk}", flush=True)
    subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", apk], check=True)
    subprocess.run([tools / "apksigner", "verify", apk], check=True)
    with ZipFile(apk) as package:
        libs = {f for f in package.namelist() if f.startswith("lib/") and f.endswith(".so")}
        if {f.split("/")[1] for f in libs} != abis:
            raise ValueError(f"Unexpected ABIs in {apk}")
        if any(Path(f).name in {"libclash.so", "libbridge.so"} for f in libs):
            raise ValueError(f"Legacy core in {apk}")
        if "assets/api.json" in package.namelist():
            raise ValueError(f"Test schema in {apk}")
        for abi in abis:
            if f"lib/{abi}/libconcord_jni.so" not in libs:
                raise ValueError(f"Missing JNI bridge for {abi}")
            for name in ("libconcord.so", "libconcord_tsnet.so"):
                original = Path("core/build/generated/concord/jniLibs") / abi / name
                if sha256(package.read(f"lib/{abi}/{name}")).digest() != sha256(original.read_bytes()).digest():
                    raise ValueError(f"Unexpected {name} for {abi}")
        return size_report(apk, package, abis)


if __name__ == "__main__":
    root = Path(os.environ["ANDROID_HOME"]) / "build-tools"
    tools = max(
        (p for p in root.iterdir() if p.name.replace(".", "").isdigit()),
        key=lambda p: tuple(map(int, p.name.split("."))),
    )
    output = Path("androidApp/build/outputs/apk/release")
    abis = {"arm64-v8a", "x86_64"}
    for split in sorted(abis | {"universal"}):
        apk, = output.glob(f"*-{split}-release.apk")
        report = check_apk(apk, abis if split == "universal" else {split}, tools)
        print(report)
        if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
            with open(summary, "a", encoding="utf-8") as output_file:
                print(report, file=output_file)
