import datetime
import json
import pathlib
import re
import urllib.parse
import urllib.request

RULES_PATH = pathlib.Path("threat_rules.json")

CORE_BAD_DOMAINS = [
    "bit.ly", "tinyurl.com", "ngrok.io", "ngrok-free.app",
    "cutt.ly", "rb.gy", "is.gd", "t.ly", "free-gift",
    ".xyz", ".top", ".tk", ".ml", ".ga", ".cf", ".gq", ".icu"
]

CORE_SCAM_KEYWORDS = [
    "kyc", "account blocked", "urgent", "lottery", "verify pan",
    "apk", "reward", "aadhaar update", "pan suspended", "electricity bill",
    "claim prize", "bank suspended", "pm kisan apk", "challan apk", "rto challan"
]

SAFE_WHITELIST_DOMAINS = {
    "google.com", "github.com", "raw.githubusercontent.com", "microsoft.com",
    "apple.com", "whatsapp.com", "facebook.com", "instagram.com", "amazon.in",
    "amazon.com", "youtube.com", "play.google.com", "virustotal.com", "npci.org.in"
}

HEX64_RE = re.compile(r"^[0-9a-f]{64}$")
DOMAIN_RE = re.compile(r"^[a-z0-9.-]+\.[a-z]{2,}$")


def fetch_lines(url: str, max_bytes: int = 2 * 1024 * 1024) -> list[str]:
    req = urllib.request.Request(url, headers={"User-Agent": "Brahmastra-ThreatSync/1.0"})
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            data = resp.read(max_bytes).decode("utf-8", errors="ignore")
            return [line.strip() for line in data.splitlines() if line.strip() and not line.startswith("#")]
    except Exception as exc:
        print(f"[warn] Feed skipped ({url}): {exc}")
        return []


def extract_domain(url_str: str) -> str | None:
    try:
        parsed = urllib.parse.urlparse(url_str if "://" in url_str else f"http://{url_str}")
        host = (parsed.hostname or "").lower().strip(".")
        if not host or len(host) > 75 or not DOMAIN_RE.match(host):
            return None
        if host in SAFE_WHITELIST_DOMAINS or any(host.endswith(f".{s}") for s in SAFE_WHITELIST_DOMAINS):
            return None
        return host
    except Exception:
        return None


def main() -> None:
    current = {"version": 1, "badDomains": [], "scamKeywords": [], "maliciousHashes": []}
    if RULES_PATH.exists():
        try:
            current = json.loads(RULES_PATH.read_text(encoding="utf-8"))
        except Exception:
            pass

    domains: list[str] = list(CORE_BAD_DOMAINS)
    seen_domains = set(domains)

    for feed_url in (
        "https://openphish.com/feed.txt",
        "https://urlhaus.abuse.ch/downloads/text_recent/",
    ):
        for line in fetch_lines(feed_url):
            d = extract_domain(line)
            if d and d not in seen_domains:
                seen_domains.add(d)
                domains.append(d)
                if len(domains) >= 450:
                    break
        if len(domains) >= 450:
            break

    hashes: list[str] = []
    seen_hashes = set()
    for line in fetch_lines("https://bazaar.abuse.ch/export/txt/sha256/recent/"):
        h = line.lower().strip()
        if HEX64_RE.match(h) and h not in seen_hashes:
            seen_hashes.add(h)
            hashes.append(h)
            if len(hashes) >= 1500:
                break

    # Keep existing hashes if live feed temporarily returned empty
    if not hashes and isinstance(current.get("maliciousHashes"), list):
        hashes = [h.lower() for h in current["maliciousHashes"] if isinstance(h, str) and HEX64_RE.match(h.lower())][:1500]

    old_payload = (
        current.get("badDomains", []),
        current.get("scamKeywords", []),
        current.get("maliciousHashes", []),
    )
    new_payload = (domains, CORE_SCAM_KEYWORDS, hashes)

    if old_payload == new_payload:
        print("No threat rule changes detected.")
        return

    next_version = int(current.get("version", 1)) + 1
    out = {
        "version": next_version,
        "updated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d"),
        "badDomains": domains,
        "scamKeywords": CORE_SCAM_KEYWORDS,
        "maliciousHashes": hashes,
    }

    encoded = json.dumps(out, indent=2)
    if len(encoded.encode("utf-8")) > 480 * 1024:
        out["maliciousHashes"] = out["maliciousHashes"][:800]
        encoded = json.dumps(out, indent=2)

    RULES_PATH.write_text(encoded + "\n", encoding="utf-8")
    print(f"Updated threat_rules.json -> v{next_version} ({len(out['badDomains'])} domains, {len(out['maliciousHashes'])} hashes)")


if __name__ == "__main__":
    main()
