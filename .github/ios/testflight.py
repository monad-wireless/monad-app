# /// script
# requires-python = ">=3.10"
# dependencies = ["pyjwt[crypto]==2.10.1"]
# ///
"""App Store Connect steps of .github/workflows/build.yml.

  gate        Writes upload=true to $GITHUB_OUTPUT when App Store Connect does not list the build
              in gradle.properties yet. A rejected or expired build is listed, so a used build
              number is never uploaded again.
  distribute  Waits until the uploaded build is processed, then sets What to Test from
              app-store/what-to-test.md. Adding the build to the external group stays manual.

Reads ASC_KEY_ID, ASC_ISSUER_ID and ASC_KEY_PATH from the environment.
"""

import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

import jwt

ROOT = Path(__file__).resolve().parents[2]
BUNDLE_ID = "dev.dubec.monad"
API = "https://api.appstoreconnect.apple.com/v1"


def fail(message: str):
    sys.exit(f"::error::{message}")


def gradle_version() -> tuple[str, str]:
    props = dict(
        line.split("=", 1) for line in (ROOT / "gradle.properties").read_text().splitlines() if line.startswith("monad.")
    )
    return props["monad.version"], props["monad.versionCode"]


def token() -> str:
    now = int(time.time())
    return jwt.encode(
        {"iss": os.environ["ASC_ISSUER_ID"], "iat": now, "exp": now + 15 * 60, "aud": "appstoreconnect-v1"},
        Path(os.environ["ASC_KEY_PATH"]).read_text(),
        algorithm="ES256",
        headers={"kid": os.environ["ASC_KEY_ID"], "typ": "JWT"},
    )


def call(method: str, path: str, params: dict | None = None, body: dict | None = None) -> dict:
    url = API + path + ("?" + urllib.parse.urlencode(params) if params else "")
    request = urllib.request.Request(
        url,
        data=json.dumps(body).encode() if body else None,
        method=method,
        headers={"Authorization": f"Bearer {token()}", "Content-Type": "application/json"},
    )
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            raw = response.read()
    except urllib.error.HTTPError as error:
        fail(f"{method} {path} -> HTTP {error.code}: {error.read().decode(errors='replace')}")
    return json.loads(raw) if raw else {}


def find_build(version: str, build: str) -> dict | None:
    apps = call("GET", "/apps", {"filter[bundleId]": BUNDLE_ID})["data"]
    if len(apps) != 1:
        fail(f"expected one app with bundle id {BUNDLE_ID}, found {len(apps)}")
    builds = call(
        "GET",
        "/builds",
        {"filter[app]": apps[0]["id"], "filter[version]": build, "filter[preReleaseVersion.version]": version},
    )["data"]
    return builds[0] if builds else None


def gate(version: str, build: str) -> None:
    found = find_build(version, build)
    if found:
        print(f"::notice::{version} ({build}) is already on App Store Connect "
              f"({found['attributes']['processingState']}). Bump monad.versionCode to upload.")
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        out.write(f"upload={'false' if found else 'true'}\n")


def distribute(version: str, build: str) -> None:
    deadline = time.monotonic() + 45 * 60
    while True:
        found = find_build(version, build)
        state = found["attributes"]["processingState"] if found else "NOT_LISTED"
        print(f"{version} ({build}): {state}", flush=True)
        if state == "VALID":
            break
        if state in ("FAILED", "INVALID") or time.monotonic() > deadline:
            fail(f"{version} ({build}) not processed: {state}")
        time.sleep(60)

    text = (ROOT / "app-store/what-to-test.md").read_text().strip()
    if len(text) > 4000:
        fail(f"What to Test has {len(text)} characters, the limit is 4000")
    localizations = call("GET", f"/builds/{found['id']}/betaBuildLocalizations")["data"]
    en = next((loc for loc in localizations if loc["attributes"]["locale"] == "en-US"), None)
    if en:
        call("PATCH", f"/betaBuildLocalizations/{en['id']}",
             body={"data": {"type": "betaBuildLocalizations", "id": en["id"], "attributes": {"whatsNew": text}}})
    else:
        call("POST", "/betaBuildLocalizations", body={"data": {
            "type": "betaBuildLocalizations",
            "attributes": {"locale": "en-US", "whatsNew": text},
            "relationships": {"build": {"data": {"type": "builds", "id": found["id"]}}},
        }})
    print(f"::notice::{version} ({build}) is in TestFlight with What to Test. Add it to the external group by hand.")


if __name__ == "__main__":
    commands = {"gate": gate, "distribute": distribute}
    if len(sys.argv) != 2 or sys.argv[1] not in commands:
        fail(f"usage: testflight.py {{{'|'.join(commands)}}}")
    commands[sys.argv[1]](*gradle_version())
