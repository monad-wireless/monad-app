"""App Store Connect steps around a CI upload of the iOS app.

Two subcommands, both called from .github/workflows/build.yml:

  exists      Is build <build> of version <version> already on App Store Connect? Prints
              `exists=true|false` for $GITHUB_OUTPUT. A rejected or expired build is still listed,
              so a burned build number is never retried.
  distribute  After `xcodebuild -exportArchive` uploaded the build: wait until App Store Connect has
              processed it, then set "What to Test". Adding the build to the external group (and
              so to Beta App Review) stays manual in App Store Connect, by decision of 2026-12-10.

Authentication is an App Store Connect API team key (ES256 JWT, at most 20 minutes per token).
Every HTTP error ends the run with the response body; nothing is retried or skipped silently.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

import jwt

API = "https://api.appstoreconnect.apple.com/v1"
WHATS_NEW_LIMIT = 4000  # App Store Connect's limit for betaBuildLocalizations.whatsNew
POLL_SECONDS = 60


def fail(message: str) -> None:
    sys.exit(f"::error::{message}")


class AppStoreConnect:
    def __init__(self, key_id: str, issuer_id: str, key_path: Path) -> None:
        self._key_id = key_id
        self._issuer_id = issuer_id
        self._key = key_path.read_text()
        self._token = ""
        self._expires = 0

    def _bearer(self) -> str:
        now = int(time.time())
        if now >= self._expires - 60:
            self._expires = now + 19 * 60
            self._token = jwt.encode(
                {"iss": self._issuer_id, "iat": now, "exp": self._expires, "aud": "appstoreconnect-v1"},
                self._key,
                algorithm="ES256",
                headers={"kid": self._key_id, "typ": "JWT"},
            )
        return self._token

    def call(self, method: str, path: str, params: dict[str, str] | None = None, body: dict | None = None) -> dict:
        url = API + path + ("?" + urllib.parse.urlencode(params) if params else "")
        request = urllib.request.Request(
            url,
            data=json.dumps(body).encode() if body is not None else None,
            method=method,
            headers={"Authorization": f"Bearer {self._bearer()}", "Content-Type": "application/json"},
        )
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                raw = response.read()
        except urllib.error.HTTPError as error:
            fail(f"{method} {path} -> HTTP {error.code}: {error.read().decode(errors='replace')}")
        return json.loads(raw) if raw else {}


def app_id(asc: AppStoreConnect, bundle_id: str) -> str:
    apps = asc.call("GET", "/apps", {"filter[bundleId]": bundle_id})["data"]
    if len(apps) != 1:
        fail(f"expected one App Store Connect app with bundle id {bundle_id}, found {len(apps)}")
    return apps[0]["id"]


def find_build(asc: AppStoreConnect, app: str, version: str, build: str) -> dict | None:
    builds = asc.call(
        "GET",
        "/builds",
        {"filter[app]": app, "filter[version]": build, "filter[preReleaseVersion.version]": version},
    )["data"]
    if len(builds) > 1:
        fail(f"App Store Connect lists {len(builds)} builds for {version} ({build})")
    return builds[0] if builds else None


def wait_until_processed(asc: AppStoreConnect, app: str, version: str, build: str, timeout_min: int) -> str:
    deadline = time.monotonic() + timeout_min * 60
    while True:
        found = find_build(asc, app, version, build)
        state = found["attributes"]["processingState"] if found else "NOT_LISTED_YET"
        print(f"build {version} ({build}): {state}", flush=True)
        if state == "VALID":
            return found["id"]
        if state in ("FAILED", "INVALID"):
            fail(f"App Store Connect rejected build {version} ({build}) at processing: {state}")
        if time.monotonic() > deadline:
            fail(f"build {version} ({build}) not processed after {timeout_min} min, last state {state}")
        time.sleep(POLL_SECONDS)


def set_what_to_test(asc: AppStoreConnect, build_id: str, text: str, locale: str) -> None:
    if len(text) > WHATS_NEW_LIMIT:
        fail(f"What to Test is {len(text)} characters, App Store Connect accepts {WHATS_NEW_LIMIT}")
    existing = asc.call("GET", f"/builds/{build_id}/betaBuildLocalizations")["data"]
    match = [loc for loc in existing if loc["attributes"]["locale"] == locale]
    if match:
        asc.call(
            "PATCH",
            f"/betaBuildLocalizations/{match[0]['id']}",
            body={"data": {"type": "betaBuildLocalizations", "id": match[0]["id"], "attributes": {"whatsNew": text}}},
        )
    else:
        asc.call(
            "POST",
            "/betaBuildLocalizations",
            body={
                "data": {
                    "type": "betaBuildLocalizations",
                    "attributes": {"locale": locale, "whatsNew": text},
                    "relationships": {"build": {"data": {"type": "builds", "id": build_id}}},
                }
            },
        )
    print(f"What to Test set ({locale}, {len(text)} characters)")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("command", choices=["exists", "distribute"])
    parser.add_argument("--key-id", required=True)
    parser.add_argument("--issuer-id", required=True)
    parser.add_argument("--key-path", required=True, type=Path)
    parser.add_argument("--bundle-id", required=True)
    parser.add_argument("--version", required=True, help="CFBundleShortVersionString, e.g. 1.2.0")
    parser.add_argument("--build", required=True, help="CFBundleVersion, e.g. 29")
    parser.add_argument("--what-to-test", type=Path, help="plain-text file for What to Test")
    parser.add_argument("--locale", default="en-US")
    parser.add_argument("--timeout-min", type=int, default=45)
    args = parser.parse_args()

    asc = AppStoreConnect(args.key_id, args.issuer_id, args.key_path)
    app = app_id(asc, args.bundle_id)

    if args.command == "exists":
        found = find_build(asc, app, args.version, args.build)
        if found:
            state = found["attributes"]["processingState"]
            # stderr: stdout is appended to $GITHUB_OUTPUT, which accepts only key=value lines.
            print(f"::notice::build {args.version} ({args.build}) is already on App Store Connect ({state}); "
                  "bump monad.versionCode to upload this commit", file=sys.stderr)
        print(f"exists={'true' if found else 'false'}")
        return

    build_id = wait_until_processed(asc, app, args.version, args.build, args.timeout_min)
    if args.what_to_test:
        set_what_to_test(asc, build_id, args.what_to_test.read_text().strip(), args.locale)
    print(f"::notice::build {args.version} ({args.build}) is ready in TestFlight; "
          "add it to the external group in App Store Connect by hand")


if __name__ == "__main__":
    main()
