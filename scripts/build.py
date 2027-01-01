#!/usr/bin/env python3
"""TinyWasmDroid — one build command for Windows, Linux and macOS.

    python3 scripts/build.py

On Linux/macOS it runs scripts/build-web.sh directly. On Windows it runs the
same script inside WSL2 (which has Rust, JDK 17 and the Android build tools).
Environment variables such as TINYWASM_SKIP_WASM=1 or
TINYWASM_FETCH_UPSTREAM=1 are passed through.
"""
import os
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPT = os.path.join(ROOT, "scripts", "build-web.sh")


def wsl_path(p):
    p = os.path.abspath(p).replace("\\", "/")
    if len(p) >= 2 and p[1] == ":":
        return "/mnt/" + p[0].lower() + p[2:]
    return p


def main():
    env = os.environ.copy()
    if sys.platform == "win32":
        distro = env.get("TINYWASM_WSL_DISTRO", "")
        base = ["wsl"] + (["-d", distro] if distro else []) + ["--"]
        try:
            check = subprocess.run(base + ["bash", "-lc", "echo ok"], capture_output=True, text=True)
            if check.returncode or "ok" not in check.stdout:
                raise RuntimeError(check.stderr.strip() or check.stdout.strip())
        except Exception as e:
            print("WSL2 is required to build on Windows: " + str(e), file=sys.stderr)
            print("Install WSL2 and a Linux distro (e.g. wsl --install -d Ubuntu), then re-run.", file=sys.stderr)
            return 1
        cmd = base + ["env", "TINYWASM_HOME=" + wsl_path(ROOT), "bash", wsl_path(SCRIPT)]
        # WSL needs PATH to include ~/.cargo/bin; build-web.sh already adds it.
    else:
        cmd = ["bash", SCRIPT]
    print("Running:", " ".join(cmd), flush=True)
    return subprocess.call(cmd, env=env, cwd=ROOT)


if __name__ == "__main__":
    sys.exit(main())
