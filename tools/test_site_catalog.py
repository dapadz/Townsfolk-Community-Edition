"""Run with python3 -B -m unittest discover -s tools -p test_site_catalog.py."""

import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

if __package__:
    from .site_catalog import load_catalog
else:
    from site_catalog import load_catalog


ROOT = Path(__file__).resolve().parents[1]
BASE = "https://github.com/dapadz/Townsfolk-Community-Edition/blob/main/docs/reference/"


def by_anchor(kind, lang="en"):
    return {card["url"].split("#")[-1]: card for card in load_catalog(ROOT, lang, kind)}


class CatalogTests(unittest.TestCase):
    def test_complete_ordered_bilingual_catalogs(self):
        for kind, total, groups in (("professions", 57, 7), ("buildings", 60, 9)):
            keys = []
            for lang, suffix in (("en", ".md"), ("ru", ".ru.md")):
                cards = load_catalog(ROOT, lang, kind)
                self.assertEqual(len(cards), total)
                self.assertEqual(len({card["group"] for card in cards}), groups)
                keys.append([card["url"].split("#")[-1] for card in cards])
                self.assertEqual(len(set(keys[-1])), total)
                for card, key in zip(cards, keys[-1]):
                    with self.subTest(kind=kind, lang=lang, anchor=key):
                        self.assertEqual(set(card), {"name", "group", "summary", "url", "icon", "details"})
                        self.assertEqual(card["url"], f"{BASE}{kind}{suffix}#{key}")
                        self.assertTrue(card["details"])
                        fields = [card["name"], card["group"], card["summary"]]
                        for label, text in card["details"]:
                            fields.extend([label, text])
                        for field in fields:
                            self.assertTrue(field.strip())
                            self.assertNotRegex(field, r"[\n\r`<>]|\]\(|\*\*|####")
                        icon = Path(card["icon"])
                        self.assertFalse(icon.is_absolute())
                        prefix = "contract_" if kind == "professions" else "emblem_"
                        self.assertEqual(icon.name, prefix + key + ".png")
                        self.assertTrue((ROOT / icon).is_file())
            self.assertEqual(keys[0], keys[1])

    def test_contracts_and_optional_job_fields(self):
        jobs = by_anchor("professions")
        for key in ("mayor", "trader", "unemployed", "child", "pensioner", "visitor", "merchant"):
            self.assertNotIn(key, jobs)
        self.assertEqual(jobs["farmer"]["name"], "Farmer")
        self.assertEqual(jobs["farmer"]["details"], [
            ("Workplace", "Farm"), ("Attributes", "Strength × 2 + Vitality"), ("Contract", "4 emeralds")
        ])
        self.assertEqual(dict(jobs["gardener"]["details"])["Workplace"], "Flower garden, Orchard")
        self.assertNotIn("Workplace", dict(jobs["explorer"]["details"]))
        self.assertEqual(dict(jobs["guard"]["details"])["Pay"], "Municipal payroll")
        ru = by_anchor("professions", "ru")
        self.assertEqual(ru["farmer"]["name"], "Фермер")
        self.assertEqual(dict(ru["farmer"]["details"])["Контракт"], "изумруды × 4")

    def test_building_staff_emblem_and_multi_paragraph_setup(self):
        buildings = by_anchor("buildings")
        hall = buildings["town_hall"]
        self.assertEqual(hall["summary"], "Place a lectern or bell and keep the entrance clear.")
        self.assertEqual(dict(hall["details"])["Staff"], "Mayor, Trader")
        self.assertEqual(dict(buildings["storage"]["details"])["Emblem"], "Wandering Merchant · 5 emeralds")
        apartment = dict(buildings["apartment_block"]["details"])
        self.assertNotIn("Staff", apartment)
        self.assertIn("Apartment by door", apartment["Setup"])
        self.assertIn("There is no rent.", apartment["Setup"])
        ru = by_anchor("buildings", "ru")
        self.assertIn("±16 бл.", dict(ru["farm"]["details"])["Размещение"])

    def test_uses_supplied_root_even_without_images_or_sources(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            path = root / "docs/reference/professions.md"
            path.parent.mkdir(parents=True)
            path.write_text(
                '<a id="group-0"></a>\n## Crafts\n<a id="test"></a>\n### Weaver\n'
                'Weaves **wool**.\nLuck × 2 + Strength · [Contract](items.md#contract_test) · 1 emerald\n',
                encoding="utf-8",
            )
            card, = load_catalog(root, "en", "professions")
            self.assertEqual(card["icon"], "")
            self.assertEqual(card["summary"], "Weaves wool.")
            path.write_text(path.read_text(encoding="utf-8") * 2, encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "duplicate"):
                load_catalog(root, "en", "professions")

    def test_invalid_page_selection(self):
        for lang, kind in (("de", "professions"), ("en", "../README")):
            with self.assertRaises(ValueError):
                load_catalog(ROOT, lang, kind)


if __name__ == "__main__":
    unittest.main()
