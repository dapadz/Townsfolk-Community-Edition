#!/usr/bin/env python3
"""Build the bilingual, self-contained GitHub Pages site from the project tree."""

import json
import shutil
import xml.etree.ElementTree as ET
from html import escape
from pathlib import Path
from string import Template

from check_site import check_site
from prepare_release import changelog_entry
from site_catalog import load_catalog

ROOT = Path(__file__).resolve().parents[1]
SITE = ROOT / "website"
OUTPUT = ROOT / "build/site"
ICONS = ROOT / "src/main/resources/assets/townsfolk/textures/item"
REPO = "https://github.com/dapadz/Townsfolk-Community-Edition"
BASE = "https://dapadz.github.io/Townsfolk-Community-Edition/"
DOCS = REPO + "/blob/main/docs"
SCENES = {"market": "hero", "patrol": "scene-patrol", "festival": "scene-festival", "tavern": "scene-tavern"}
PAGES = ("index", "professions", "buildings", "install")
SYMBOLS = ET.parse(SITE / "symbols.svg").getroot()


def svg_icons():
    # Inline the small symbols so a local file preview does not require a server.
    ET.register_namespace("", "http://www.w3.org/2000/svg")
    return {
        symbol.get("id") + "_icon": '<svg aria-hidden="true" viewBox="0 0 24 24">'
        + "".join(ET.tostring(child, encoding="unicode") for child in symbol) + "</svg>"
        for symbol in SYMBOLS
    }


def template(name, values):
    return Template((SITE / (name + ".html")).read_text(encoding="utf-8")).substitute(values)


def url(lang, page):
    folder = "ru/" if lang == "ru" else ""
    return BASE + folder + ("" if page == "index" else page + ".html")


def metadata():
    props = dict(
        line.split("=", 1) for line in (ROOT / "gradle.properties").read_text().splitlines()
        if line.startswith(("mod_version=", "minecraft_version=", "neo_version="))
    )
    version, minecraft = props["mod_version"], props["minecraft_version"]
    filename = f"townsfolk-ce-{version}-mc{minecraft}-neoforge.jar"
    return dict(
        version=version, minecraft=minecraft, neoforge=props["neo_version"], filename=filename,
        release=f"{REPO}/releases/tag/v{version}", latest=f"{REPO}/releases/latest",
        jar=f"{REPO}/releases/download/v{version}/{filename}", repo=REPO, docs=DOCS,
        social_image=BASE + "assets/share.jpg", **svg_icons(),
    )


def copy_assets(destination):
    destination.mkdir(parents=True)
    (destination / "icons").mkdir()
    shutil.copytree(SITE / "fonts", destination / "fonts")
    for filename in ("style.css", "site.js", "banner.svg", "share.jpg"):
        shutil.copyfile(SITE / filename, destination / filename)
    for name in ("wiki_book", "village_ledger", "emblem_town_hall", "emblem_tavern", "contract_baker"):
        shutil.copyfile(ICONS / f"{name}.png", destination / f"icons/{name}.png")
    source = ROOT / "docs/assets"
    shutil.copyfile(source / "branding/townsfolk-ce.png", destination / "townsfolk-ce.png")
    for photo in SCENES.values():
        shutil.copyfile(source / f"screenshots/{photo}.png", destination / f"{photo}.png")
    for scene in ("complex", "farm", "watch"):
        for edition in ("eli", "ce"):
            filename = f"{edition}-{scene}.png"
            shutil.copyfile(source / "comparisons" / filename, destination / filename)


def home(data, catalog):
    stats = [
        (len(catalog["professions"]), "contract_baker", "professions.html"),
        (len(catalog["buildings"]), "emblem_town_hall", "buildings.html"),
        (64, "emblem_tavern", f"{DOCS}/reference/professions{data['suffix']}#group-7"),
        (16, "wiki_book", f"{DOCS}/reference/compatibility{data['suffix']}"),
    ]
    figures = "".join(
        f'<a href="{link}"><img width="48" height="48" class="pixel" alt="" '
        f'src="{data["assets"]}icons/{icon}.png"><span><strong>{count}</strong>{label}</span></a>'
        for (count, icon, link), label in zip(stats, data["stats"])
    )
    scenes = [[data["assets"] + name + ".png", data[key]] for key, name in SCENES.items()]
    controls, panels = [], []
    for key, (title, old, new) in data["comparisons"].items():
        controls.append(f'<button aria-controls="{key}" aria-pressed="false">{escape(title)}</button>')
        panels.append(f'<div class="pair" id="{key}"><h3>{escape(title)}</h3>')
        for edition, label, caption in (("eli", data["original"], old), ("ce", "Community Edition", new)):
            panels.append(
                f'<figure><button data-photo aria-label="{data["expand"]} · {title} · {label}">'
                f'<img src="{data["assets"]}{edition}-{key}.png" loading="lazy" alt="{title} · {label}">'
                f'<span>{label}</span></button><figcaption>{escape(caption)}</figcaption></figure>'
            )
        panels.append("</div>")
    return template("home", dict(data, figures=figures, scenes=json.dumps(scenes),
                                 controls="".join(controls), comparisons="".join(panels)))


def catalog_page(data, entries):
    options = "".join(f"<option>{escape(group)}</option>" for group in dict.fromkeys(e["group"] for e in entries))
    cards = []
    for entry in entries:
        icon = ROOT / entry["icon"]
        shutil.copyfile(icon, OUTPUT / "assets/icons" / icon.name)
        fields = "".join(f"<dt>{escape(label)}</dt><dd>{escape(value)}</dd>" for label, value in entry["details"])
        anchor = entry["url"].split("#")[-1]
        cards.append(
            f'<details class="card" id="{anchor}" data-group="{escape(entry["group"])}">'
            f'<summary><img src="{data["assets"]}icons/{icon.name}" class="pixel" width="46" height="46" alt="" loading="lazy">'
            f'<span><small>{escape(entry["group"])}</small><strong>{escape(entry["name"])}</strong></span>'
            f'<span class="plus" aria-hidden="true"></span><span class="summary">{escape(entry["summary"])}</span></summary>'
            f'<dl>{fields}</dl><a class="more" href="{entry["url"]}">{data["more"]} {data["right_icon"]}</a></details>\n'
        )
    return template("catalog", dict(data, options=options, cards="".join(cards)))


def installation(data):
    links = {
        "neoforge": "https://neoforged.net/",
        "migration": f"{DOCS}/migration/2.0.0{data['suffix']}",
        "installation": f"{DOCS}/getting-started/installation{data['suffix']}",
        "configuration": f"{DOCS}/getting-started/configuration{data['suffix']}",
    }
    steps = "".join(
        f'<li><h2>{escape(title)}</h2><p>{escape(body)}</p><a href="{links[key]}">{escape(label)}</a></li>'
        for title, body, label, key in data["steps"]
    )
    return template("install", dict(data, steps=steps))


def render(lang, page, common, catalog):
    header = common["titles"][page]
    title = header if page == "index" else f"{header} | Townsfolk Community Edition"
    description = common["descriptions"][page]
    nav = []
    for key, label in common["nav"].items():
        current = ' aria-current="page"' if key == page else ""
        nav.append(f'<a href="{key}.html"{current}>{label}</a>')
    path = page + ".html"
    languages = "".join(
        f'<span aria-current="true">{language.upper()}</span>' if language == lang else
        f'<a hreflang="{language}" lang="{language}" href="{prefix}{path}">{language.upper()}</a>'
        for language, prefix in (("en", "../"), ("ru", "ru/"))
    )
    schema = {
        "@context": "https://schema.org", "@type": "WebPage", "name": title,
        "url": url(lang, page), "description": description, "inLanguage": lang,
        "about": {"@type": "SoftwareApplication", "name": "Townsfolk Community Edition",
                  "applicationCategory": "GameApplication", "softwareVersion": common["version"],
                  "downloadUrl": common["latest"], "url": REPO},
    }
    data = dict(common, lang=lang, page=page, heading=common["nav"][page],
                nav="".join(nav), languages=languages, title=escape(title), description=escape(description),
                canonical=url(lang, page), en_url=url("en", page), ru_url=url("ru", page),
                schema=json.dumps(schema, ensure_ascii=False).replace("<", "\\u003c"))
    if page == "index":
        data["body"] = home(data, catalog)
    elif page == "install":
        data["body"] = installation(data)
    else:
        data["body"] = catalog_page(data, catalog[page])
    return template("layout", data)


def main():
    if OUTPUT.exists():
        shutil.rmtree(OUTPUT)
    copy_assets(OUTPUT / "assets")
    base = metadata()
    sitemap = ET.Element("urlset", xmlns="http://www.sitemaps.org/schemas/sitemap/0.9")
    for lang in ("en", "ru"):
        ru = lang == "ru"
        suffix = ".ru.md" if ru else ".md"
        title, _ = changelog_entry(ROOT / ("CHANGELOG" + suffix), base["version"], "")
        content = json.loads((SITE / f"{lang}.json").read_text(encoding="utf-8"))
        content.update(base, assets="../assets/" if ru else "assets/", suffix=suffix, watch=escape(title),
                       locale="ru_RU" if ru else "en_US", alt_locale="en_US" if ru else "ru_RU")
        catalog = {kind: load_catalog(ROOT, lang, kind) for kind in ("professions", "buildings")}
        folder = OUTPUT / "ru" if ru else OUTPUT
        folder.mkdir(exist_ok=True)
        for page in PAGES:
            html = render(lang, page, content, catalog)
            (folder / f"{page}.html").write_text(html, encoding="utf-8")
            ET.SubElement(ET.SubElement(sitemap, "url"), "loc").text = url(lang, page)
    ET.indent(sitemap)
    ET.ElementTree(sitemap).write(OUTPUT / "sitemap.xml", encoding="utf-8", xml_declaration=True)
    check_site(OUTPUT)
    print(f"Built and checked {2 * len(PAGES)} pages in {OUTPUT}")


if __name__ == "__main__":
    main()
