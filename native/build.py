"""Compile the same pinned, dependency-free TinyASR engine for each client.
Only the upstream Rust sources are fetched. Weights are a runtime download.
"""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys

HERE = Path(__file__).resolve().parent
BUILD = HERE / "build"
REV = "c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
SRC = BUILD / REV
ABIS = {"arm64-v8a": "aarch64-linux-android", "armeabi-v7a": "armv7-linux-androideabi",
        "x86": "i686-linux-android", "x86_64": "x86_64-linux-android"}


def run(*args, **kwargs):
    subprocess.run(args, check=True, **kwargs)


def prepare():
    BUILD.mkdir(exist_ok=True)
    if not (SRC / "src/lib.rs").exists():
        # A normal clone would also download >1 GB of model weights.
        run("git", "init", "-q", SRC)
        run("git", "sparse-checkout", "set", "src", cwd=SRC)
        url = "https://github.com/dkaraush/tinyasr.git"
        run("git", "config", "remote.origin.url", url, cwd=SRC)
        run("git", "config", "remote.origin.promisor", "true", cwd=SRC)
        run("git", "config", "remote.origin.partialclonefilter", "blob:none", cwd=SRC)
        run("git", "fetch", "--filter=blob:none", "--depth=1", "origin", REV, cwd=SRC)
        run("git", "checkout", "--detach", REV, cwd=SRC)
    if subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=SRC).decode().strip() != REV:
        raise RuntimeError("Unexpected TinyASR revision")
    run("git", "diff", "--exit-code", "HEAD", "--", "src", cwd=SRC)


def compile_lib(target=None):
    out = BUILD / (target or "desktop")
    out.mkdir(exist_ok=True)
    flags = ["rustc", "--edition=2024", "-O", "-C", "relocation-model=pic"]
    if target:
        run("rustup", "target", "add", target)
        flags += ["--target", target]
        if target == "armv7-linux-androideabi":
            flags += ["-C", "target-feature=+neon"]
    lib = out / "libtinyasr.rlib"
    run(*flags, "--crate-name", "tinyasr", "--crate-type", "rlib", "--cfg", 'feature="std"',
        SRC / "src/lib.rs", "-o", lib)
    run(*flags, "--crate-name", "dictate_asr", "--crate-type", "staticlib" if target else "cdylib",
        "--extern", f"tinyasr={lib}", HERE / "bridge.rs", "--out-dir", out)
    return out


def android(ndk, dest):
    host = {"darwin": "darwin", "win32": "windows"}.get(sys.platform, "linux")
    tools = ndk / "toolchains/llvm/prebuilt" / (host + "-x86_64") / "bin"
    clang = tools / ("clang.exe" if os.name == "nt" else "clang")
    if not clang.exists():
        raise SystemExit("Install Android NDK r28+ and set ANDROID_NDK_HOME")
    for abi, triple in ABIS.items():
        out = compile_lib(triple)
        lib = dest / abi / "libdictate_asr.so"
        lib.parent.mkdir(exist_ok=True, parents=True)
        run(clang, "--target=" + triple.replace("armv7-", "armv7a-") + "24",
            "-shared", "-fPIC", "-O2", "-Wl,--exclude-libs,ALL", "-Wl,-z,max-page-size=16384",
            "-Wl,--no-undefined", HERE / "android.c", out / "libdictate_asr.a",
            "-ldl", "-lm", "-llog", "-o", lib)


def ios():
    os.environ["IPHONEOS_DEPLOYMENT_TARGET"] = "16.0"
    device = compile_lib("aarch64-apple-ios")
    sim = compile_lib("aarch64-apple-ios-sim")
    intel = compile_lib("x86_64-apple-ios")
    lib = "libdictate_asr.a"
    run("xcrun", "lipo", "-create", sim / lib, intel / lib, "-output", BUILD / lib)
    dest = HERE.parent / "ios/Vendor/DictateASR.xcframework"
    if dest.exists():
        shutil.rmtree(dest)
    run("xcodebuild", "-create-xcframework", "-library", device / lib, "-library", BUILD / lib, "-output", dest)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("platform", choices=["desktop", "android", "ios"])
    parser.add_argument("--ndk", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    prepare()
    if args.platform == "android":
        android(args.ndk, args.output)
    elif args.platform == "ios":
        ios()
    else:
        name = {"darwin": "libdictate_asr.dylib", "win32": "dictate_asr.dll"}.get(sys.platform, "libdictate_asr.so")
        shutil.copy2(compile_lib() / name, HERE.parent / "dictation" / name)
