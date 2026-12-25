"""Reads the titles of a researcher's public works from ORCID.

ORCID offers a public API for this. Google Scholar does not, and its terms do not allow scraping.
Titles from there can be pasted in instead.
"""

import re

import httpx

URL = "https://pub.orcid.org/v3.0/{}/works"
PATTERN = re.compile(r"\d{4}-\d{4}-\d{4}-\d{3}[\dX]")
MAX_TITLES = 100


class OrcidError(RuntimeError):
    """ORCID could not be reached or gave an unexpected answer."""


def is_valid(orcid: str) -> bool:
    """Checks the form and the check digit (ISO 7064 MOD 11-2), which catches most typos."""
    if not PATTERN.fullmatch(orcid):
        return False
    digits = orcid.replace("-", "")
    total = 0
    for digit in digits[:-1]:
        total = (total + int(digit)) * 2
    check = (12 - total % 11) % 11
    return digits[-1] == ("X" if check == 10 else str(check))


def fetch_titles(orcid: str, client: httpx.Client) -> list[str] | None:
    """Titles without duplicates, or None if nobody has this ORCID iD."""
    try:
        response = client.get(URL.format(orcid), headers={"Accept": "application/json"})
        if response.status_code == 404:
            return None
        response.raise_for_status()
        groups = response.json()["group"]
        # A group is one work, possibly reported by several sources. One title is enough.
        works = [group["work-summary"][0] for group in groups if group["work-summary"]]
        titles = [work["title"]["title"]["value"] for work in works if work.get("title")]
    except (httpx.HTTPError, ValueError, KeyError, TypeError) as error:
        raise OrcidError(str(error)) from error
    cleaned = (" ".join(title.split()) for title in titles)
    return list({title.lower(): title for title in cleaned if title}.values())[:MAX_TITLES]
