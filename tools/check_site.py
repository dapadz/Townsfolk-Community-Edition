"""Validate the generated Pages tree offline, including cross-language links."""

import json
import re
import xml.etree.ElementTree as ET
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urljoin, urlsplit

BASE = "https://dapadz.github.io/Townsfolk-Community-Edition/"
PAGES = {"index.html": 0, "install.html": 0, "professions.html": 57, "buildings.html": 60}


class _Page(HTMLParser):
    def __init__(self):
        super().__init__()
        self.ids, self.links, self.meta, self.languages = set(), [], {}, {}
        self.cards, self.capture = 0, ""

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if "id" in a:
            if not a["id"] or a["id"] in self.ids:
                raise ValueError(f"Empty or duplicate ID: {a['id']}")
            self.ids.add(a["id"])
        self.links.extend(a[k] for k in ("href", "src") if k in a)
        self.links.extend("#" + key for key in a.get("aria-controls", "").split())
        if tag == "html":
            self.meta["lang"] = a["lang"]
        elif tag == "details" and "card" in a.get("class", "").split():
            self.cards += 1
        elif tag == "link" and a.get("rel") == "alternate":
            self.languages[a["hreflang"]] = a["href"]
        elif tag == "link" and a.get("rel") == "canonical":
            self.meta["canonical"] = a["href"]
        elif tag == "meta" and "content" in a:
            self.meta[a.get("property") or a.get("name")] = a["content"]
        elif tag == "title" or (tag == "script" and "type" in a):
            self.capture = a.get("type", tag)

    def handle_endtag(self, tag):
        self.capture = ""

    def handle_data(self, data):
        if self.capture:
            self.meta[self.capture] = self.meta.get(self.capture, "") + data


def check_site(output: Path) -> None:
    """Parse each page once. Resolve fragments after collecting IDs for all pages."""
    files = {f.relative_to(output).as_posix() for f in output.rglob("*") if f.is_file() and f.stat().st_size}
    ids, links, urls, site = {}, [], set(), urlsplit(BASE)
    for lang, prefix in (("en", ""), ("ru", "ru/")):
        for name, count in PAGES.items():
            path = prefix + name
            suffix = "" if name == "index.html" else name
            url = BASE + prefix + suffix
            urls.add(url)
            page = _Page()
            try:
                page.feed((output / path).read_text(encoding="utf-8"))
                page.close()
                m = page.meta
                if page.cards != count or m["lang"] != lang:
                    raise ValueError(f"Expected {lang}, {count} cards")
                if page.languages != {"en": BASE + suffix, "ru": BASE + "ru/" + suffix, "x-default": BASE + suffix}:
                    raise ValueError("Invalid hreflang links")
                if m["canonical"] != url or m["og:url"] != url or not m["og:image"].startswith(BASE + "assets/"):
                    raise ValueError("Invalid canonical URL or Open Graph metadata")
                if m["og:type"] != "website" or not m["og:locale"].startswith(lang + "_"):
                    raise ValueError("Invalid Open Graph type or locale")
                for field in ("title", "description"):
                    if not m[field].strip() or m[field] != m["og:" + field]:
                        raise ValueError(f"Inconsistent {field}")
                schema = json.loads(m["application/ld+json"])
                expected = {"@context": "https://schema.org", "@type": "WebPage", "url": url, "inLanguage": lang}
                if any(schema[key] != value for key, value in expected.items()):
                    raise ValueError("Invalid JSON-LD")
                if name == "index.html":
                    page.links.extend(src for src, _ in json.loads(m["application/json"]))
                ids[path] = page.ids
                links.extend((path, link) for link in page.links + [m["og:image"]])
            except (KeyError, ValueError, TypeError) as error:
                raise ValueError(f"{path}: {error}") from error
    for path in files:
        if path.endswith(".css"):
            css = (output / path).read_text(encoding="utf-8")
            links.extend((path, ref) for ref in re.findall(r"""url\(\s*['"]?([^'")\s]+)""", css))
    for path, ref in links:
        resolved = urlsplit(urljoin(BASE + path, ref))
        if resolved.netloc != site.netloc or resolved.scheme == "data":
            continue
        target = unquote(resolved.path).removeprefix(site.path)
        if not target or target.endswith("/"):
            target += "index.html"
        if not ref or target not in files or (resolved.fragment and unquote(resolved.fragment) not in ids.get(target, ())):
            raise ValueError(f"{path}: broken link {ref!r}")
    sitemap = ET.parse(output / "sitemap.xml")
    if sorted(e.text or "" for e in sitemap.findall("./{*}url/{*}loc")) != sorted(urls):
        raise ValueError("Sitemap URLs differ from canonical URLs")
