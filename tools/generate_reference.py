#!/usr/bin/env python3
"""Regenerate the bilingual player reference from this checkout, using Python 3.9+.

Run python3 tools/generate_reference.py at the repository root. Generation uses no
network or external packages. The editor notes, worked examples and chains are
curated alongside the data-driven cards. Review them when game logic changes.
"""

import argparse
import json
import re
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VERSION = next(
    line.partition("=")[2].strip()
    for line in (ROOT / "gradle.properties").read_text(encoding="utf-8").splitlines()
    if line.startswith("mod_version=")
)
JAVA = ROOT / "src/main/java/com/eli/townsfolk"
ASSETS = ROOT / "src/main/resources/assets/townsfolk"
DATA = ROOT / "src/main/resources/data/townsfolk"
OUT = ROOT / "docs/reference"
TITLES = {
    "professions": ("Professions", "Профессии"),
    "buildings": ("Buildings", "Здания"),
    "items": ("Items and crafting", "Предметы и рецепты"),
    "production-chains": ("Production chains", "Производственные цепочки"),
    "commands": ("Commands", "Команды"),
}


def read(path):
    return path.read_text(encoding="utf-8")


def extract(pattern, source):
    match = re.search(pattern, source, re.S)
    if not match:
        raise ValueError(f"Source format changed: {pattern}")
    return match.group(1)


def groups(rows):
    return [(en, ru, keys.split()) for en, ru, keys in rows]


JOBS = groups([
    ("Food and crops", "Поля и питание",
     "farmer gardener vine_grower miller baker chef fisherman hunter butcher brewer winemaker"),
    ("Herds and produce", "Животные и продукты",
     "cattle_keeper goatherd shepherd swineherd rabbit_keeper poultry_keeper dairyman cheesemaker beekeeper groom tamer"),
    ("Materials and crafts", "Ресурсы и ремёсла",
     "lumberjack miner blacksmith toolmaker armorer tailor artist enchanter"),
    ("Trade and transport", "Торговля и перевозки",
     "shopkeeper jeweler banker courier carrier explorer"),
    ("Public safety", "Безопасность",
     "guard guard_cook judge jailer firefighter"),
    ("Care and education", "Здоровье и образование",
     "physician nurse apothecary herbalist bath_attendant teacher nanny scholar writer"),
    ("Hospitality and community", "Заведения и общественная жизнь",
     "tavern_keeper bard dancer bouncer priest church_attendant groundskeeper"),
    ("Other residents and visitors", "Другие жители и гости",
     "unemployed child pensioner mayor trader visitor merchant"),
])

SITES = groups([
    ("Housing and public spaces", "Жильё и общественные места",
     "town_hall house_small house_medium house_large apartment_block town_square park"),
    ("Farms and gathering", "Растениеводство и промыслы",
     "farm orchard flower_garden vineyard apiary dock hunter_hut lumberyard mine"),
    ("Animal holdings", "Загоны и питомники",
     "cowshed goat_pen sheepfold pigsty rabbitry chicken_coop stable pet_pasture"),
    ("Food and drink", "Еда и напитки",
     "mill bakery cheese_dairy butchery kitchen brewery winery"),
    ("Workshops", "Мастерские",
     "forge tool_workshop armorer_shop tailor_shop workshop"),
    ("Trade and transport", "Торговля и перевозки",
     "general_store jewelry_shop storage courier_yard bank"),
    ("Watch and justice", "Стража и правосудие",
     "barracks guard_post armoury guard_kitchen court jail fire_station"),
    ("Care, education and worship", "Лечение, образование и духовная жизнь",
     "herbalist_hut hospital bathhouse school library church graveyard"),
    ("Hospitality", "Заведения для гостей",
     "tavern pub wine_house family_inn inn"),
])

GOODS = groups([
    ("Village tools", "Управление поселением",
     "village_ledger wiki_book survey_tool tree_ribbon townsfolk_spawn_egg mission_board trade_sign poster"),
    ("Equipment and clothing", "Снаряжение и одежда",
     "millstone spear flute holy_symbol wool_clothes jail_door gravestone washing_line"),
    ("Furniture", "Мебель",
     "chair spruce_chair dark_oak_chair school_desk spruce_school_desk dark_oak_school_desk "
     "pew spruce_pew dark_oak_pew market_stall spruce_market_stall dark_oak_market_stall"),
    ("Seeds, food and drink", "Семена, еда и напитки",
     "flower_seeds hop_seeds hops grape_seeds grapes flour mixed_feed fried_egg cheese "
     "cream butter cottage_cheese yogurt mug_of_beer wine"),
    ("Medical supplies", "Медицинские запасы",
     "herbal_remedy herbal_tea bandage fever_tonic healing_salve splint recovery_broth potent_remedy"),
    ("Festival goods", "Праздничные товары",
     "toffee_apple lucky_horseshoe hot_cross_bun painted_egg honey_cake flower_garland "
     "midsummer_punch sun_charm harvest_loaf corn_dolly soul_cake remembrance_candle "
     "mince_pie christmas_bauble mulled_wine roast_goose"),
])


def load_data():
    profession = read(JAVA / "entity/Profession.java")
    jobs = {}
    for key, label, site, primary, secondary, enabled in re.findall(
            r'(\w+)\(\s*Text\.t\("([^"]+)"\),\s*(\w+\.?\w*),\s*Stat\.(\w+),\s*Stat\.(\w+),\s*(true|false)\)',
            profession):
        site = site.split(".")[-1].lower()
        jobs[key.lower()] = (label, [] if site == "null" else [site], primary, secondary, enabled == "true")
    building = read(JAVA / "village/building/BuildingType.java")
    sites = {key.lower(): (label, room == "true", int(radius))
             for key, label, room, radius in re.findall(
                 r'(\w+)\(\s*Text\.t\("([^"]+)"\),\s*\d+,\s*(true|false),\s*(\d+),', building)}
    alternatives = extract(r"boolean worksAt\(.*?\{(.*?)\}", profession)
    for job, site in re.findall(r"this == (\w+) && type == BuildingType\.(\w+)", alternatives):
        jobs[job.lower()][1].append(site.lower())
    venues = re.findall(r"this == (\w+)", extract(r"boolean isVenue\(\) \{(.*?)\}", building))
    for _, work, *_ in jobs.values():
        if "tavern" in work:
            work.extend(site.lower() for site in venues if site != "TAVERN")
    stats = dict(re.findall(r'(\w+)\(\s*Text\.t\("([^"]+)"\)', read(JAVA / "entity/Stat.java")))
    trades = read(JAVA / "entity/TradeTables.java")
    pricing = extract(r"int contractPrice\(.*?\{(.*?)\}", trades)
    standard = int(extract(r"default -> (\d+)", pricing))
    prices = {key: standard for key in jobs}
    for keys, value in re.findall(r"case ([A-Z_,\s]+) -> (\d+)", pricing):
        prices.update({key.strip().lower(): int(value) for key in keys.split(",")})
    emblems = defaultdict(set)
    for key, cost in re.findall(r"price\(merchantOffers, BuildingType\.(\w+), (\d+) - count", trades):
        emblems[key.lower()].add(int(cost))
    start, cost = re.search(r"ordinal\(\) >= BuildingType\.(\w+)\.ordinal\(\)\)\s*price\(merchantOffers, type, (\d+)", trades).groups()
    for key in list(sites)[list(sites).index(start.lower()):]:
        emblems[key].add(int(cost))
    payroll = extract(r"boolean service\(.*?\{(.*?)\}", read(JAVA / "village/economy/VillagePayroll.java"))
    public = {job.lower() for row in re.findall(r"case ([A-Z_,\s]+)\s*->\s*true", payroll)
              for job in re.findall(r"[A-Z_]+", row)}
    items = {f.stem for f in (ASSETS / "models/item").glob("*.json")}
    recipes = defaultdict(list)
    for f in sorted((DATA / "recipe").glob("*.json")):
        recipe = json.loads(read(f))
        key = recipe["result"]["id"]
        recipes[key].append(recipe)
    goods = GOODS + [
        ("Building emblems", "Эмблемы зданий", ["emblem_" + key for key in sites]),
        ("Profession contracts", "Контракты", ["contract_" + k for k, v in jobs.items() if v[-1]]),
    ]
    for groups_, required in ((JOBS, jobs), (SITES, sites), (goods, items)):
        actual = [key for _, _, keys in groups_ for key in keys]
        if set(actual) != set(required) or len(actual) != len(required):
            raise ValueError(f"Missing, extra or duplicated cards: {set(actual) ^ set(required)}")
    if len(sites) != 60 or len(goods[-1][-1]) != 57 or len(items) != 184:
        raise ValueError("Check building, contract and item totals for this release")
    if set(sites) - set(emblems) != {"storage"}:
        raise ValueError("Review trader and wandering merchant offers")
    if set(recipes) - {"townsfolk:" + key for key in items} != {"minecraft:bread"}:
        raise ValueError("Check recipes producing vanilla items")
    return jobs, sites, stats, prices, emblems, public, goods, recipes


# A few contract tooltips name the job without describing how to start it.
DUTIES = {
    "explorer": ("Leaves during the first half of a workday and returns with treasure. Allow at least two days between expeditions. No dedicated building is required.",
                 "Отправляется за сокровищами в первой половине рабочего дня. Между экспедициями должно пройти минимум два дня. Отдельное здание не требуется."),
    "banker": ("Manages deposits and loans. Put emeralds in the bank chest and leave the lectern accessible.",
               "Принимает вклады и выдаёт займы. Положите изумруды в сундук банка и освободите подход к кафедре."),
    "beekeeper": ("Collects honey at level five. Leave glass bottles near the hives.",
                  "Собирает мёд при пятом уровне наполнения улья. Приготовьте пустые бутылочки."),
    "blacksmith": ("Smelts raw iron, copper and gold with coal or charcoal. Builds and repairs municipal golems.",
                   "Выплавляет железо, медь и золото. Для плавки нужен каменный или древесный уголь. Собирает и ремонтирует городских големов."),
    "carrier": ("Buys cargo for the external market. Provide three portions of food, a horse and a saddle.",
                "Закупает товар для внешнего рынка. Для поездки нужны три порции еды, лошадь и седло."),
    "dancer": ("Performs for guests. Open a vacancy and leave room for the performance.",
               "Выступает для гостей. Откройте вакансию и оставьте в зале свободную площадку."),
    "firefighter": ("Puts out fires. Leave buckets and a path to the water source.",
                    "Тушит пожары. Запасите вёдра и оставьте проход к источнику воды."),
    "herbalist": ("Uses shears to gather flowers and mushrooms for bottled remedies.",
                  "Собирает цветы и грибы для настоек. Понадобятся ножницы и пустые бутылочки."),
    "hunter": ("Takes a bow, four arrows, a sword and three food items on a hunting trip. Trips are at least two days apart.",
               "Берёт на охоту лук, четыре стрелы, меч и три порции еды. Между выездами проходит минимум два дня."),
    "jailer": ("Looks after prisoners. Supply food and check the route to each cell.",
               "Присматривает за заключёнными. Запасите еду и проверьте проходы к камерам."),
    "jeweler": ("Buys diamonds, emeralds and amethyst shards for resale at a counter.",
                "Скупает для перепродажи алмазы, изумруды и осколки аметиста. Нужен прилавок."),
    "miller": ("Mills wheat into flour and makes mixed feed. A furnace or smoker also allows bread production.",
               "Мелет пшеницу и готовит комбикорм. С печью или коптильней может выпекать хлеб."),
    "nanny": ("Escorts children to school and home. Check that they can reach the entrance.",
              "Отводит детей в школу и провожает домой. Проверьте подходы к входу."),
    "shopkeeper": ("Buys goods for resale. Leave access to both the counter and the stock chest.",
                   "Закупает товары для перепродажи. Оставьте проходы к прилавку и сундуку."),
    "tailor": ("Uses a loom to turn four wool blocks into one outfit.",
               "Из четырёх блоков шерсти шьёт один комплект одежды. Нужен ткацкий станок."),
    "writer": ("Needs a lectern. Uses three sheets of paper and one leather to make a book.",
               "Работает за кафедрой. На одну книгу расходует три листа бумаги и одну кожу."),
    "nurse": ("Cares for patients on the ward and at home. Stock medicine and meals.",
              "Ухаживает за больными в палате и дома. Подготовьте лекарства и еду."),
    "physician": ("Examines patients, makes rounds and visits homes. Add a lectern and chairs for consultations.",
                  "Осматривает пациентов, обходит палаты и выезжает на дом. Для консультаций поставьте кафедру и стулья."),
    "apothecary": ("Restocks medicines, starting with those in shortest supply. Provide a brewing stand.",
                   "Готовит лекарства, начиная с самых дефицитных. Нужна зельеварка."),
    "guard": ("Patrols streets, responds to alarms and draws gear from the armoury. Reserve a barracks bed for each guard.",
              "Обходит улицы, реагирует на тревогу и получает снаряжение в оружейной. Подготовьте в казарме по кровати на каждого стражника."),
    "mayor": ("Sells contracts and the village ledger. Speak to the mayor to claim the charter.",
              "Продаёт контракты и Деревенскую книгу. К старосте обращаются за правом управления городом."),
    "trader": ("Sells emblems, supplies and the millstone. Check the offers at the hall.",
               "Продаёт эмблемы зданий, припасы и жернова. Ищите торговца в ратуше."),
    "visitor": ("Visits the village and can rent a room.", "Приезжает в город и может снять комнату."),
    "merchant": ("Arrives with a changing selection of goods.", "Привозит в город меняющийся ассортимент товаров."),
    "child": ("Attends school and grows up before becoming eligible for employment.",
              "Учится в школе. Получить профессию сможет после взросления."),
    "unemployed": ("Can apply for a vacancy or accept a contract.",
                   "Может откликнуться на вакансию или принять контракт."),
    "pensioner": ("Has retired from work. Contracts are no longer available.",
                  "Завершил трудовую деятельность. Новые контракты недоступны."),
}

BUILDING_NOTES = {
    "forge": ("Add a chest and a furnace or blast furnace. Each batch turns four raw metals of one kind into four ingots using one coal or charcoal. For a municipal golem, supply 36 unreserved iron ingots and one pumpkin. Leave a clear exit.",
              "Поставьте сундук и обычную или плавильную печь. Четыре единицы одного необработанного металла дают четыре слитка за один каменный или древесный уголь. Для городского голема запасите 36 свободных железных слитков и тыкву. Оставьте свободный выход."),
    "barracks": ("Provide one bed per guard. Store meat and wolf armour here for patrol dogs. In the ledger, open Safety to check shifts and purchases.",
                 "Нужна отдельная кровать на каждого стражника. Держите здесь мясо и волчью броню для служебных собак. Смены и закупки проверяйте в разделе «Безопасность» Деревенской книги."),
    "guard_post": ("Place a post near a continuous public road. The automatic beat uses up to eight stops. For a custom route select up to sixteen street positions in Safety. The debug overlay compares verified segments with the path currently in use.",
                   "Разместите пост рядом с непрерывной дорогой. Автоматический обход включает до восьми точек. В разделе «Безопасность» можно задать до шестнадцати точек вручную. В отладке сравните проверенные участки с текущим путём стражника."),
}



INGREDIENTS = {
    "amethyst_shard": "осколок аметиста", "apple": "яблоко", "baked_potato": "печёный картофель",
    "barrel": "бочка", "base_furniture_planks": "мебельные доски", "bell": "колокол",
    "birch_leaves": "берёзные листья", "blue_bed": "синяя кровать", "book": "книга", "bow": "лук",
    "bowl": "миска", "bread": "хлеб", "brown_mushroom": "коричневый гриб", "carrot": "морковь",
    "chest": "сундук", "cobblestone": "булыжник", "compass": "компас", "cookie": "печенье",
    "cream": "сливки", "dandelion": "одуванчик", "dark_oak_planks": "доски из тёмного дуба",
    "dyes": "краситель", "egg": "яйцо", "feed_grains": "кормовое зерно", "flour": "мука",
    "flower_seeds": "семена цветов", "flowers": "цветок", "furnace": "печь",
    "glass_bottle": "пустая бутылочка", "glowstone_dust": "светокаменная пыль",
    "gold_ingot": "золотой слиток", "golden_apple": "золотое яблоко", "golden_carrot": "золотая морковь",
    "grapes": "виноград", "gravestone": "надгробие", "hay_block": "сноп сена", "honeycomb": "соты",
    "hops": "хмель", "ink_sac": "чернильный мешок", "iron_bars": "железные прутья",
    "iron_chestplate": "железный нагрудник", "iron_ingot": "железный слиток",
    "iron_nugget": "кусочек железа", "iron_pickaxe": "железная кирка", "item_frame": "рамка",
    "lantern": "фонарь", "lead": "поводок", "leather": "кожа", "lectern": "кафедра",
    "milk_bottle": "бутылка молока", "milk_bucket": "ведро молока", "note_block": "нотный блок",
    "oak_door": "дубовая дверь", "oak_sapling": "саженец дуба", "paper": "бумага",
    "planks": "любые доски", "red_dye": "красный краситель", "red_mushroom": "красный гриб",
    "saddle": "седло", "shears": "ножницы", "small_flowers": "небольшой цветок",
    "sponge": "губка", "spruce_planks": "еловые доски", "stick": "палка", "stone": "камень",
    "stone_bricks": "каменные кирпичи", "string": "нить", "sugar": "сахар",
    "sweet_berries": "сладкие ягоды", "vine": "лианы", "water_bucket": "ведро воды",
    "wheat": "пшеница", "wheat_seeds": "семена пшеницы", "white_candle": "белая свеча",
    "wooden_hoe": "деревянная мотыга", "wool": "шерсть",
}


def render(data, ru):
    jobs, sites, stats, prices, emblems, public, goods, recipes = data
    lang = json.loads(read(ASSETS / "lang" / ("ru_ru.json" if ru else "en_us.json")))
    suffix = ".ru.md" if ru else ".md"

    def t(en, rus):
        return rus if ru else en

    def link(page, name=None, key=""):
        return f"[{name or TITLES[page][ru]}]({page}{suffix}{'#' + key if key else ''})"

    def role(key):
        return link("professions", lang[jobs[key][0]], key)

    def building(key):
        return link("buildings", lang[sites[key][0]], key)

    def item(key):
        return lang.get("item.townsfolk." + key) or lang["block.townsfolk." + key]

    def icon(key):
        path = ASSETS / "textures/item" / (key + ".png")
        return (f'<img src="../../{path.relative_to(ROOT).as_posix()}" width="32" height="32" alt=""> '
                if path.is_file() else "")

    def header(page):
        switch = f"[English]({page}.md)" if ru else f"[Русский]({page}.ru.md)"
        index = t("[Guide](../README.md)", "[Руководство](../README.ru.md)")
        return [f"# {TITLES[page][ru]} · Townsfolk CE {VERSION}",
                " · ".join([index, switch] + [link(k) for k in TITLES if k != page])]

    def sections(lines, groups_):
        lines.append(" · ".join(f"[{group[ru]}](#group-{i})" for i, group in enumerate(groups_)))
        for i, group in enumerate(groups_):
            lines.append(f'<a id="group-{i}"></a>\n\n## {group[ru]}')
            yield group[2]

    def heading(key, title, image):
        return f'<a id="{key}"></a>\n\n### {icon(image)}{title}'

    def price(value):
        return t(f"{value} emeralds", f"изумруды × {value}")

    def marker(key):
        if key == "storage":
            return role("merchant") + " · " + price(5)
        return role("trader") + " · " + price(t(" or ", " или ").join(map(str, sorted(emblems[key]))))

    pages = {k: header(k) for k in TITLES}
    lines = pages["professions"]
    lines.extend([t("There are 57 jobs with contracts. The final section covers seven other roles.",
                    "В городе 57 профессий с контрактами. В последнем разделе собраны ещё семь ролей жителей и гостей."),
                  lang["village.wiki.staff_body"].split("\n\n@")[0],
                  t("For a direct hire, use a contract on an adult resident. Children, pensioners, the mayor and the trader cannot be reassigned. Guards must be unmarried. "
                    "The first attribute counts twice when evaluating applicants. Prices are the mayor’s base offers before discounts.",
                    "Для ручного назначения примените контракт ко взрослому жителю. Дети, пенсионеры, староста и торговец не принимают контракты. В стражу берут тех, кто не состоит в браке. "
                    "При оценке кандидатов первая характеристика учитывается дважды. Цены у старосты указаны до скидок.")])
    for keys in sections(lines, JOBS):
        for key in keys:
            label, work, primary, secondary, enabled = jobs[key]
            contract = "contract_" + key
            lines.append(heading(key, lang[label], contract))
            lines.append(DUTIES[key][ru] if key in DUTIES else lang["tooltip.townsfolk.profession." + key])
            info = [", ".join(map(building, work))] if work else []
            if enabled:
                info.extend([f"{lang[stats[primary]]} × 2 + {lang[stats[secondary]]}",
                             link("items", t("Contract", "Контракт"), contract) + " · " + price(prices[key])])
            if key in public:
                info.append(t("Municipal payroll", "Оплата из казны"))
            if info:
                lines.append(" · ".join(info))
    lines = pages["buildings"]
    lines.extend([t("For each of the 60 sites, look up the emblem, staff and equipment. Select the emblem for its recipe or trading source. "
                    "Place supplies inside the marked area and check the entrance from the street.",
                    "Для каждого из 60 зданий указаны эмблема, персонал и оснащение. Нажмите на эмблему, чтобы найти рецепт или продавца. "
                    "Разместите запасы в границах разметки и проверьте вход со стороны улицы."),
                  t("For outdoor sites, the automatic scan extends from the entrance or frame anchor by the given distance along each horizontal axis, six blocks down and eight up. "
                    "In an enclosed room, the walls define the space. The trade prices below are before discounts.",
                    "Для открытых участков указана дальность автоматического поиска от входа или опоры рамки по каждой горизонтальной оси. По высоте поиск охватывает шесть блоков вниз и восемь вверх. "
                    "В закрытом помещении границы задают стены. Торговые цены указаны без скидок.")])
    for keys in sections(lines, SITES):
        for key in keys:
            label, enclosed, radius = sites[key]
            emblem = "emblem_" + key
            lines.append(heading(key, lang[label], emblem))
            staff = [role(k) for k, v in jobs.items() if key in v[1] and k != "child"]
            area = lang["village.wiki.room"] if enclosed else (
                lang["village.wiki.outdoors"] + t(f" (±{radius} blocks)", f" (±{radius} бл.)"))
            lines.append(" · ".join([area] + staff))
            note = BUILDING_NOTES[key][ru] if key in BUILDING_NOTES else lang["village.wiki.building." + key]
            lines.append(note.replace("\n@", "\n\n#### ").replace("%%", "%"))
            lines.append(link("items", item(emblem), emblem) + " · " + marker(key))


    festivals = {event: (lang[label], int(day) + 1, place)
                 for event, label, day, place in re.findall(
                     r'(\w+)\(\s*Text\.t\("([^"]+)"\),\s*(\d+),\s*Calendar.Gathering\.(\w+)',
                     read(JAVA / "village/Calendar.java"))}
    seasonal = {}
    for event, entries in re.findall(r"case (\w+) ->(.*?)(?=case |};)",
                                     read(JAVA / "village/community/FestivalGoods.java"), re.S):
        for key, maker in re.findall(r"ModItems\.(\w+)\.get\(\),\s*Profession\.(\w+)", entries):
            seasonal[key.lower()] = (event, maker.lower())
    if len(festivals) != 7 or set(seasonal) != set(GOODS[5][2]):
        raise ValueError("Check festival dates and goods")

    def ingredient(raw):
        if isinstance(raw, list):
            return "(" + t(" or ", " или ").join(map(ingredient, raw)) + ")"
        name = (raw.get("item") or raw["tag"]).split(":")[-1]
        return t(name.replace("_", " "), INGREDIENTS[name])

    def craft(recipe):
        condition = ""
        for rule in recipe.get("neoforge:conditions", []):
            if rule["type"] == "neoforge:not":
                mod = {"vinery": "Vinery", "brewery": "Brewery"}[rule["value"]["modid"]]
                condition = t(f"Without {mod} · ", f"Без {mod} · ")
            elif rule.get("modid") == "farmersdelight":
                condition = "Farmer’s Delight · "
            else:
                raise ValueError(rule)
        if "pattern" in recipe:
            pattern = "/".join(recipe["pattern"]).replace(" ", "·")
            symbols = ", ".join(f"`{k}` = {ingredient(v)}" for k, v in recipe["key"].items())
            inputs = f"`{pattern}` {symbols}"
        else:
            counts = Counter(map(ingredient, recipe["ingredients"]))
            inputs = " + ".join(k if n == 1 else f"{n} × {k}" for k, n in counts.items())
        return f"{condition}{inputs} → **{recipe['result'].get('count', 1)}**"

    def source(key):
        if key.startswith("contract_"):
            job = key[len("contract_"):]
            return " · ".join([role(job), role("mayor"), price(prices[job])])
        if key.startswith("emblem_"):
            site = key[len("emblem_"):]
            return building(site) + " · " + marker(site)
        if key in seasonal:
            event, maker = seasonal[key]
            title, day, _ = festivals[event]
            return f"{role(maker)} · {title}" + t(f" (day {day})", f" (день {day})")
        if key == "village_ledger":
            return role("mayor") + t(" · 1 emerald", " · 1 изумруд")
        if key == "mission_board":
            return role("mayor") + " · " + price(8)
        if key == "millstone":
            return role("trader") + " · " + price(4) + "<br>" + role("toolmaker")
        if key in {"flower_seeds", "grape_seeds", "hop_seeds"}:
            return role("trader") + t(" · 4 for 1 emerald", " · 4 шт. за 1 изумруд")
        if key == "pew":
            return role("trader") + t(" · 3 for 2 emeralds", " · 3 шт. за 2 изумруда")
        if key == "townsfolk_spawn_egg":
            return t("Creative inventory", "Творческий режим")
        jobs_for_items = {"spear": "armorer", "flute": "toolmaker", "grapes": "vine_grower",
                          "hops": "brewer", "fried_egg": "chef"}
        if key in jobs_for_items:
            return role(jobs_for_items[key])
        return ""

    lines = pages["items"]
    lines.extend([t("Find any of the 184 items by name or ID. For console commands, use the full ID including `townsfolk:`. "
                    "Only player recipes are shown here. See the production chains for workshop batches.",
                    "Ищите любой из 184 предметов по названию или идентификатору. Для команд используйте полное имя с префиксом `townsfolk:`. "
                    "В таблицах приведены рецепты игрока. Рецепты для работников собраны в разделе о производственных цепочках."),
                  t("**Reading the grid.** `/` starts a new row and `·` leaves a slot empty. Without a grid, arrange the ingredients in any order. "
                    "The number after → is the output. Each line is a separate option. Prices are in emeralds before discounts.",
                    "**Как читать схему.** `/` отделяет ряды сверху вниз, `·` обозначает пустую ячейку. Без схемы ингредиенты можно разместить в любом порядке. "
                    "Число после → показывает выход. Каждая строка описывает отдельный способ получения. Цены указаны в изумрудах до скидок."),
                  t("Base furniture planks include any planks except spruce and dark oak. Feed grains include wheat and, with Farm & Charm, oats and barley. "
                    "Smelt one flour in a furnace for one loaf of bread.",
                    "Для обычной мебели подойдут любые доски, кроме еловых и досок из тёмного дуба. Кормовое зерно включает пшеницу, а с Farm & Charm также овёс и ячмень. "
                    "Из одной порции муки в печи получается один хлеб.")])
    for keys in sections(lines, goods):
        rows = [t("| Item | Recipe or source |", "| Предмет | Рецепт или способ получения |"), "| --- | --- |"]
        for key in keys:
            options = [craft(r) for r in recipes.get("townsfolk:" + key, [])]
            if other := source(key):
                options.append(other)
            if not options:
                raise ValueError(key)
            rows.append(f'| <a id="{key}"></a>{icon(key)}**{item(key)}**<br>`townsfolk:{key}` | {"<br>".join(options)} |')
        lines.append("\n".join(rows))

    lines = pages["commands"]
    lines.extend([t("Both calendar commands require permission level 2. Run them in chat with the leading slash or in the server console without it. "
                    "The calendar is shared by all villages and dimensions on the server.",
                    "Обе команды календаря требуют уровня прав 2. В чате вводите их с начальным слешем, в консоли сервера без него. "
                    "У всех поселений и измерений сервера общий календарь."),
                  "## " + t("Check the date", "Узнать дату"), "```mcfunction\n/townsfolk calendar\n```",
                  t("The village year has 96 days. Day 1 is Sunday and the first market is on day 5, Thursday. "
                    "Markets repeat every seven days. The weekday of each festival changes from year to year.",
                    "В году 96 дней. День 1 приходится на воскресенье, первый рынок открывается в день 5, в четверг. "
                    "Рынок повторяется каждые семь дней. День недели для каждого праздника меняется от года к году."),
                  "## " + t("Set the date", "Изменить дату"),
                  "```mcfunction\n/townsfolk calendar set <" + t("day", "день") + ">\n```",
                  t("Replace `<day>` with a positive whole number counted from the start of year one. "
                    "For example, `/townsfolk calendar set 69` selects the first harvest festival and `/townsfolk calendar set 97` starts year two.",
                    "Вместо `<день>` введите целое число от 1, считая с начала первого года. "
                    "Команда `/townsfolk calendar set 69` выбирает первый праздник урожая, а `/townsfolk calendar set 97` открывает второй год."),
                  t("Changing the date resets progress through the calendar day. The sun stays in place. "
                    "Skipping days does not credit workshops with extra shifts. Sleep advances the calendar, while `/time set` changes the daylight clock.",
                    "При смене даты отсчёт текущего календарного дня начинается заново. Солнце остаётся на месте. "
                    "За пропущенные дни мастерские не получат дополнительных смен. Сон продвигает календарь, а `/time set` меняет время суток."),
                  "## " + t("Festival dates", "Даты праздников")])
    places = {"BELL": t("Bell", "Колокол"), "CHURCH": building("church"), "GRAVEYARD": building("graveyard")}
    table = [t("| Day of year | Festival | Gathering place |", "| День года | Праздник | Место сбора |"), "| ---: | --- | --- |"]
    table.extend(f"| {day} | {title} | {places[place]} |" for title, day, place in festivals.values())
    lines.extend(["\n".join(table), "## " + t("Minecraft commands for a test world", "Команды Minecraft для тестового мира"),
                  t("Run these in chat as a player with command access. Replace an ID using the item index.",
                    "Введите эти команды в чате от лица игрока с правами на выдачу предметов. Другие идентификаторы найдёте в справочнике предметов."),
                  "```mcfunction\n/give @s townsfolk:village_ledger\n/give @s townsfolk:survey_tool\n"
                  "/give @s townsfolk:emblem_town_hall\n/give @s townsfolk:contract_guard\n```"])


    lines = pages["production-chains"]

    def batch_table(workplaces, rows):
        lines.append(" → ".join(map(building, workplaces.split())))
        table = [t("| Worker | Supplies for one batch | Output |", "| Работник | Материалы на одну партию | Выход |"),
                 "| --- | --- | --- |"]
        for job, en, rus, result_en, result_ru in rows:
            table.append(f"| {role(job)} | {t(en, rus)} | {t(result_en, result_ru)} |")
        lines.append("\n".join(table))

    lines.extend([t("Use these quantities to stock workplaces. Each row describes one possible employee batch. "
                    "Workers choose tasks based on demand, existing stocks and available materials. One shift may include several batches or none. "
                    "For crafting by hand, open the item index.",
                    "По этим таблицам удобно пополнять запасы мастерских. Одна строка соответствует одной возможной партии. "
                    "Работники учитывают спрос, остатки и наличие сырья. За смену может получиться несколько партий или ни одной. "
                    "Рецепты для самостоятельного изготовления ищите в справочнике предметов."),
                  t("**Before opening a workshop**, mark the building, install the equipment, assign a worker and leave space in accessible storage. "
                    "Fuel in these tables means **one coal or charcoal** per batch.",
                    "**Перед открытием мастерской** разметьте здание, установите оборудование, назначьте работника и оставьте место в доступных сундуках. "
                    "Под топливом в таблицах подразумевается **одна единица каменного или древесного угля** на партию."),
                  "## " + t("Wheat, flour and bread", "Пшеница, мука и хлеб")])
    batch_table("farm mill bakery", [
        ("miller", "3 wheat", "3 пшеницы", "4 flour", "4 порции муки"),
        ("miller", "2 feed grains + 1 carrot", "2 порции зерна + 1 морковь", "4 mixed feed", "4 порции комбикорма"),
        ("miller", "3 flour + fuel", "3 порции муки + топливо", "3 bread", "3 буханки хлеба"),
        ("baker", "3 flour + fuel", "3 порции муки + топливо", "3 bread", "3 буханки хлеба"),
        ("baker", "1 pumpkin + 1 egg + 1 sugar + fuel", "1 тыква + 1 яйцо + 1 сахар + топливо", "1 pumpkin pie", "1 тыквенный пирог"),
        ("baker", "2 wheat + 1 cocoa bean + fuel", "2 пшеницы + 1 порция какао-бобов + топливо", "8 cookies", "8 печений"),
        ("baker", "3 flour + 1 fruit + fuel", "3 порции муки + 1 фрукт + топливо", "3 harvest loaves", "3 праздничных каравая"),
    ])
    lines.extend([t("**Example.** Nine wheat supply three milling batches. The resulting twelve flour and four coal supply four baking batches for twelve loaves. "
                    "Place a millstone at the mill. A miller with a furnace or smoker can also bake plain bread while fewer than 12 loaves are on sale there.",
                    "**Пример расчёта.** Девяти единиц пшеницы хватит на три помола. Полученные двенадцать порций муки и четыре угля дадут четыре партии выпечки, всего двенадцать буханок. "
                    "На мельнице нужны жернова. Если добавить печь или коптильню, мельник сможет печь обычный хлеб, пока в продаже на мельнице меньше 12 буханок."),
                  t("The bakery makes harvest loaves on days 68 and 69 of each year if it has fewer than eight for sale. Supply fruit in advance.",
                    "Пекарня готовит праздничные караваи на 68-й и 69-й дни каждого года, если в продаже осталось меньше восьми. Заранее привезите фрукты."),
                  "## " + t("Milk, cream and butter", "Молоко, сливки и масло"),
                  building("cowshed") + " / " + building("goat_pen") + " → " + building("cheese_dairy"),
                  t("Enable milking, feed the adult animals and leave empty buckets. At the dairy provide a cauldron. "
                    "Each batch uses one milk bucket or four milk bottles from Farmer’s Delight, and returns the empty containers.",
                    "Разрешите дойку, накормите взрослых животных и подготовьте пустые вёдра. В сыроварне поставьте котёл. "
                    "Для молочной основы нужно ведро молока или четыре бутылки молока из Farmer’s Delight. Пустая тара возвращается."),
                  t("**Choose one product per milk batch.** Milk alone yields 3 cheese. Add one bowl for 4 cream, one egg for 4 cottage cheese or one sugar for 4 yogurt. "
                    "The cheesemaker favours products in shortest supply. Two cream make two butter when butter stock is below four.",
                    "**На каждую порцию молока выбирается один продукт.** Из молока без добавок получается 3 сыра. С одной миской выйдет 4 порции сливок, с яйцом — 4 порции творога, с сахаром — 4 йогурта. "
                    "Сыродел отдаёт предпочтение продуктам с наименьшим запасом. Из двух порций сливок делает две порции масла, если в продаже меньше четырёх."),
                  "## " + t("Drink production", "Приготовление напитков")])
    batch_table("brewery", [
        ("brewer", "2 hops + 3 wheat", "2 хмеля + 3 пшеницы", "2 mugs of beer", "2 кружки пива"),
    ])
    batch_table("vineyard winery", [
        ("winemaker", "2 grapes + 1 glass bottle", "2 винограда + 1 пустая бутылочка", "1 wine", "1 бутылка вина"),
    ])
    lines.extend([t("In the base game, place a barrel inside the marked site. A winemaker can work at a vineyard if it has a barrel. "
                    "Both recipes pause at 24 units for sale. Brewery and Vinery integrations can change the stations and recipes.",
                    "Для базовых рецептов поставьте бочку внутри размеченного участка. Если бочка есть на винограднике, винодел может работать прямо там. "
                    "Изготовление напитка приостанавливается при запасе в 24 единицы на продажу. При установке Brewery и Vinery оборудование и рецепты могут измениться."),
                  "## " + t("Metalwork and guard equipment", "Обработка металла и снаряжение стражи")])
    batch_table("mine forge armorer_shop armoury", [
        ("blacksmith", "4 raw iron, copper or gold of one kind + fuel", "4 единицы одного сырья (железо, медь или золото) + топливо", "4 matching ingots", "4 соответствующих слитка"),
        ("armorer", "2 iron ingots + 1 log or plank", "2 железных слитка + 1 бревно или доска", "1 iron sword or 1 spear", "1 железный меч или 1 копьё"),
        ("armorer", "1 iron ingot + 2 logs", "1 железный слиток + 2 бревна", "1 shield", "1 щит"),
        ("armorer", "3 string + 1 log or plank", "3 нити + 1 бревно или доска", "1 bow", "1 лук"),
        ("armorer", "1 flint + 1 feather + 1 stick", "1 кремень + 1 перо + 1 палка", "4 arrows", "4 стрелы"),
    ])
    lines.extend([t("**Supply example.** For a sword and shield, budget three ingots and three logs. A stack of 32 arrows takes eight batches. "
                    "Keep the armourer’s workshop and the armoury distinct. The armourer manufactures equipment and guards collect it from armoury storage.",
                    "**Пример снабжения.** На меч и щит заложите три слитка и три бревна. Для 32 стрел нужно восемь партий. "
                    "Разделите производство и выдачу. Оружейник делает снаряжение в мастерской, а стражники получают его из запасов оружейной."),
                  "## " + t("Municipal orders", "Городские заказы"),
                  t("Set targets in **Safety**. The town checks available funds. Orders advance with the supplier at an equipped, loaded workplace. Leave room outside for handover.",
                    "В разделе **Безопасность** задайте желаемое количество защитников. Город проверит свободные средства. Заказ продвигается, пока исполнитель на месте, здание оснащено и участок загружен. Снаружи нужно место для передачи защитника."),
                  building("forge") + " · " + role("blacksmith") + "\n\n" +
                  t("**Iron golem.** Reserve 36 uncommitted iron ingots in forge containers and provide one pumpkin, plain or carved. "
                    "The quote includes 6 emeralds for labour plus the value of the materials. Assembly takes 16,000 work ticks. "
                    "Smelting all the iron from scratch would take nine batches, 36 raw iron and nine fuel.",
                    "**Железный голем.** Оставьте в сундуках кузницы 36 железных слитков, свободных от других заказов, и подготовьте обычную или вырезанную тыкву. "
                    "Стоимость складывается из 6 изумрудов за работу и цены материалов. Сборка занимает 16 000 рабочих тиков. "
                    "Если выплавлять железо с нуля, на девять партий потребуется 36 единиц необработанного железа и девять единиц угля."),
                  building("pet_pasture") + " · " + role("tamer") + " → " + building("barracks") + "\n\n" +
                  t("**Patrol dog.** Build barracks and allow animal sales at the nursery. Keep a healthy adult wolf available for sale beyond the breeding pair. "
                    "The town pays 11 emeralds. Training takes 12,000 work ticks. Supply meat and wolf armour at the barracks.",
                    "**Служебная собака.** Постройте казарму и разрешите продажу животных в питомнике. Помимо пары для разведения нужен здоровый взрослый волк, доступный для продажи. "
                    "Город платит 11 изумрудов. Подготовка занимает 12 000 рабочих тиков. Доставьте в казарму мясо и волчью броню."),
                  "## " + t("Tools and household goods", "Инструменты и предметы быта")])
    batch_table("forge tool_workshop", [
        ("toolmaker", "2 iron ingots", "2 железных слитка", "1 pair of shears", "1 пара ножниц"),
        ("toolmaker", "3 iron ingots", "3 железных слитка", "1 bucket", "1 ведро"),
        ("toolmaker", "6 cobblestone + 1 iron ingot", "6 булыжников + 1 железный слиток", "1 millstone", "1 комплект жерновов"),
        ("toolmaker", "1 log", "1 бревно", "8 sticks, 4 bowls or 1 flute", "8 палок, 4 миски или 1 флейта"),
    ])
    batch_table("sheepfold tailor_shop", [
        ("tailor", "4 wool at a loom", "4 блока шерсти на ткацком станке", "1 outfit", "1 комплект одежды"),
    ])
    batch_table("library", [
        ("writer", "3 paper + 1 leather at a lectern", "3 листа бумаги + 1 кожа за кафедрой", "1 book", "1 книга"),
    ])
    lines.extend(["## " + t("Medical supplies", "Медицинские запасы"),
                  building("herbalist_hut") + " → " + building("hospital"),
                  role("herbalist") + " · " + t("One flower, one red or brown mushroom and one glass bottle make one herbal remedy.",
                                                 "Из цветка, красного или коричневого гриба и пустой бутылочки получается одна порция лечебной настойки."),
                  role("apothecary") + " · " + t("Keep a brewing stand and supplies in the hospital. The apothecary prioritises the least stocked of eight medicines. "
                    "Production stops at two doses per bed, with a minimum target of four across all medicines. A six-bed ward therefore needs twelve doses in total.",
                    "В больнице нужны зельеварка и припасы. Аптекарь в первую очередь готовит те из восьми лекарств, которых осталось меньше всего. "
                    "Производство останавливается при запасе в две дозы на кровать, минимум четыре на всю больницу. На палату из шести коек достаточно двенадцати доз в сумме.")])
    table = [t("| Medicine | Ingredients per dose |", "| Лекарство | Состав одной дозы |"), "| --- | --- |"]
    for key in GOODS[4][2]:
        formula = craft(recipes["townsfolk:" + key][0]).split(" → ")[0]
        if key == "herbal_remedy":
            # The apothecary accepts both mushrooms. Hand crafting only uses the brown one.
            formula = t("flower + (red mushroom or brown mushroom) + glass bottle",
                        "цветок + (красный гриб или коричневый гриб) + пустая бутылочка")
        table.append(f'| {link("items", item(key), key)} | {formula} |')
    lines.append("\n".join(table))
    return {k + suffix: "\n\n".join(v).rstrip() + "\n" for k, v in pages.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Report stale pages without changing files.")
    args = parser.parse_args()
    data = load_data()
    pages = {**render(data, False), **render(data, True)}
    if not args.check:
        OUT.mkdir(exist_ok=True, parents=True)
    for name, body in pages.items():
        anchors = re.findall(r'<a id="([^"]+)"></a>', body)
        if len(anchors) != len(set(anchors)):
            raise ValueError(f"Duplicate anchor in {name}")
        for page, anchor in re.findall(r"\]\(([\w.-]+\.md)#([\w-]+)\)", body):
            if f'<a id="{anchor}"></a>' not in pages[page]:
                raise ValueError(f"Invalid target: {page}#{anchor}")
        path = OUT / name
        if args.check:
            if not path.exists() or read(path) != body:
                raise SystemExit(f"Out of date: {path}")
        else:
            path.write_text(body, encoding="utf-8")
    print(f"{len(pages)} reference pages {'verified' if args.check else 'written'}")


if __name__ == "__main__":
    main()
