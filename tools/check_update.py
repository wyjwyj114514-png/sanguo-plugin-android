"""Check a signed APK against the last published APK before an Android update."""

import argparse
import os
from pathlib import Path
import re
import subprocess
import sys


# SHA-256 of the public signing certificates of v3.0 and v3.1-preview.
# Do not learn a new identity from the candidate or the local build environment.
SIGNERS = {
    "com.sanguo.plugin": "16563cbb2023e1e1c5d11f500a2fbf4934fae414d47da165ef5fae6b98841029",
    "com.sanguo.plugin.preview": "2f461d466ca32f140e5c05d70aab67779c56124529d5c8459528d77b1e77d672",
}


def run(*args):
    result = subprocess.run(args, capture_output=True, encoding="utf-8", errors="replace")
    if result.returncode:
        raise ValueError(f"{args[0]} failed: {result.stderr.strip() or result.stdout.strip()}")
    return result.stdout


def inspect(apk, tools):
    if not apk.is_file() or apk.suffix.lower() != ".apk":
        raise ValueError(f"Expected an APK: {apk}")
    java = Path(os.environ["JAVA_HOME"]) / "bin" / "java" if os.getenv("JAVA_HOME") else "java"
    report = run(java, "-jar", tools / "lib" / "apksigner.jar",
                 "verify", "--print-certs", apk)
    certs = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$",
                       report, re.MULTILINE)
    aapt = tools / ("aapt.exe" if os.name == "nt" else "aapt")
    manifest = run(aapt, "dump", "badging", apk)
    match = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", manifest, re.MULTILINE)
    if not match or len(certs) != 1:
        raise ValueError(f"{apk.name}: expected a package, versionCode and one verified signer")
    package, code = match.groups()
    print(f"{apk.name}: {package} versionCode={code} signer={certs[0]}")
    return package, int(code), certs[0].lower()


def check(previous, candidate):
    package, code, signer = previous
    new_package, new_code, new_signer = candidate
    if package not in SIGNERS or signer != SIGNERS[package]:
        raise ValueError("Previous APK is not from a recognized release line")
    if new_package != package:
        raise ValueError("Package mismatch: separate installation, not an update")
    if new_signer != signer:
        raise ValueError("Signing certificate mismatch: keep the installed app")
    if new_code <= code:
        raise ValueError(f"versionCode must increase: {code} -> {new_code}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build-tools", type=Path, required=True, help="Android SDK build-tools directory")
    parser.add_argument("previous", type=Path, help="Last published APK of the intended release line")
    parser.add_argument("candidate", type=Path, help="Signed APK to publish")
    args = parser.parse_args()
    try:
        check(inspect(args.previous.resolve(), args.build_tools),
              inspect(args.candidate.resolve(), args.build_tools))
    except (OSError, ValueError) as error:
        print(f"BLOCKED: {error}", file=sys.stderr)
        return 1
    print("PASS: package and pinned signing certificate match; versionCode increased")
    return 0


if __name__ == "__main__":
    sys.exit(main())
