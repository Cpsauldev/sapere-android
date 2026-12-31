"""Sends a version to a track of Google Play. Only needs what Python brings.

GitHub says who is asking, and Google gives a token for an hour in exchange, so
there's no password to keep anywhere.
"""

import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

API = os.environ.get("PLAY_API", "https://androidpublisher.googleapis.com")
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
PACKAGE = "com.cpsauldev.sapere"
NOTES_LIMIT = 500

# This version doesn't have them, so its notes can't talk about them
NOT_IN_PLAY = re.compile(r"ko-fi|coffee|\btips?\b|enjoy sapere", re.IGNORECASE)


class ApiError(Exception):
    pass


def call(method, url, token=None, body=None, data=None):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    elif data is not None:
        headers["Content-Type"] = "application/octet-stream"
    elif method == "POST":
        data = b""
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            return json.loads(response.read() or b"{}")
    except urllib.error.HTTPError as error:
        text = error.read().decode(errors="replace")
        try:
            text = json.loads(text)["error"]["message"]
        except (ValueError, KeyError, TypeError):
            pass
        raise ApiError(f"{error.code}: {text}") from None


def access_token():
    provider, account = os.environ["PLAY_PROVIDER"], os.environ["PLAY_ACCOUNT"]
    audience = urllib.parse.quote(f"https://iam.googleapis.com/{provider}", safe="")
    github = call(
        "GET",
        f"{os.environ['ACTIONS_ID_TOKEN_REQUEST_URL']}&audience={audience}",
        os.environ["ACTIONS_ID_TOKEN_REQUEST_TOKEN"],
    )["value"]
    google = call("POST", "https://sts.googleapis.com/v1/token", body={
        "audience": f"//iam.googleapis.com/{provider}",
        "grantType": "urn:ietf:params:oauth:grant-type:token-exchange",
        "requestedTokenType": "urn:ietf:params:oauth:token-type:access_token",
        "scope": "https://www.googleapis.com/auth/cloud-platform",
        "subjectTokenType": "urn:ietf:params:oauth:token-type:jwt",
        "subjectToken": github,
    })["access_token"]
    return call(
        "POST",
        f"https://iamcredentials.googleapis.com/v1/projects/-/serviceAccounts/{account}:generateAccessToken",
        google,
        {"scope": [SCOPE], "lifetime": "3600s"},
    )["accessToken"]


def read_notes(folder, number):
    """The notes in every language that has them, which Play calls like the folders do."""
    notes = []
    for file in sorted(Path(folder).glob(f"*/changelogs/{number}.txt")):
        lines = file.read_text(encoding="utf-8").strip().splitlines()
        text = "\n".join(line for line in lines if not NOT_IN_PLAY.search(line))
        if len(text) > NOTES_LIMIT:
            raise SystemExit(f"{file} has {len(text)} characters, and Play takes {NOTES_LIMIT}")
        if text:
            notes.append({"language": file.parts[-3], "text": text})
    return notes


def publish(token, bundle, number, name, track, notes):
    edits = f"/androidpublisher/v3/applications/{PACKAGE}/edits"
    edit = call("POST", f"{API}{edits}", token, {})["id"]
    base = f"{API}{edits}/{edit}"
    try:
        # It's there already when a version goes on to another track
        there = call("GET", f"{base}/bundles", token).get("bundles", [])
        if number not in [it["versionCode"] for it in there]:
            sent = call("POST", f"{API}/upload{edits}/{edit}/bundles?uploadType=media", token,
                        data=Path(bundle).read_bytes())
            if sent["versionCode"] != number:
                raise SystemExit(f"The file is version {sent['versionCode']}, not {number}")

        def set_track(status):
            release = {"name": name, "versionCodes": [str(number)], "status": status, "releaseNotes": notes}
            call("PUT", f"{base}/tracks/{track}", token, {"track": track, "releases": [release]})
            call("POST", f"{base}:validate", token)

        status = "completed"
        try:
            set_track(status)
        except ApiError as error:
            # Until Google approves the app for the first time, a person has to roll it out
            if "draft app" not in str(error):
                raise
            status = "draft"
            set_track(status)
        call("POST", f"{base}:commit", token)
        return status
    except BaseException:
        try:
            call("DELETE", base, token)
        except ApiError:
            pass
        raise


def main():
    bundle, number, name, track = sys.argv[1], int(sys.argv[2]), sys.argv[3], sys.argv[4]
    notes = read_notes("metadata", number)
    try:
        status = publish(access_token(), bundle, number, name, track, notes)
    except ApiError as error:
        raise SystemExit(f"::error::Google Play said {error}") from None
    if status == "draft":
        print(f"::warning::{name} is in the track {track} as a draft. Roll it out in Play Console.")
    else:
        print(f"::notice::{name} is in the track {track} of Google Play.")


if __name__ == "__main__":
    main()
