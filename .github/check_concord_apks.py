"""Check the packaged Release splits against the verified Concord binaries."""

from hashlib import sha256
import os
from pathlib import Path
import subprocess
from zipfile import ZipFile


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
        check_apk(apk, abis if split == "universal" else {split}, tools)
