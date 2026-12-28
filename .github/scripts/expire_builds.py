"""Expire only complete CI releases, nine calendar months after publication (UTC)."""

from calendar import monthrange
from datetime import datetime, timezone
import json
import re
import subprocess


def expires_at(published):
    years, month = divmod(published.month - 1 + 9, 12)
    year = published.year + years
    month += 1
    day = min(published.day, monthrange(year, month)[1])
    return published.replace(year=year, month=month, day=day)


def expired(release, now):
    if (release["draft"] or release["prerelease"] or not release["published_at"]
            or release["author"]["login"] != "github-actions[bot]"
            or not re.fullmatch(r"dictate-build-[0-9]+", release["tag_name"])):
        return False
    published = datetime.fromisoformat(release["published_at"].replace("Z", "+00:00"))
    return now >= expires_at(published)


def main():
    now = datetime.now(timezone.utc)
    # Fetch all pages before deleting anything, so pagination cannot skip releases.
    records = subprocess.check_output([
        "gh", "api", "--paginate", "repos/{owner}/{repo}/releases?per_page=100",
        "--jq", ".[] | @json",
    ], text=True)
    for line in records.splitlines():
        release = json.loads(line)
        if expired(release, now):
            tag = release["tag_name"]
            print("Expiring", tag, flush=True)
            subprocess.run(["gh", "release", "delete", tag, "--yes", "--cleanup-tag"], check=True)


if __name__ == "__main__":
    main()
