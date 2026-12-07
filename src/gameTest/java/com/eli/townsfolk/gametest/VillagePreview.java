package com.eli.townsfolk.gametest;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.screen.book.TerrainCache;
import com.eli.townsfolk.client.screen.book.VillageOverviewScreen;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Opt-in visual fixture, present only on the development gameTest classpath. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public final class VillagePreview {
    private static final UUID VILLAGE = new UUID(0, 727);
    private static final int TODAY = 137;
    private static final int[] TABS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 1, 2, 9, 3, 3};
    private static final String[] NAMES = {
        "overview",
        "map",
        "residents",
        "buildings",
        "stocks",
        "economy",
        "events",
        "calendar",
        "vacancies",
        "policies"
    };
    private static final AtomicInteger completed = new AtomicInteger();
    private static int shot, ticks;
    private static String snapshot;

    @SubscribeEvent
    public static void preview(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("townsfolk.preview")) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null || mc.getOverlay() != null) return;
        if (snapshot == null) {
            var language = mc.getLanguageManager();
            if (!language.getSelected().equals("ru_ru")) {
                language.setSelected("ru_ru");
                language.onResourceManagerReload(mc.getResourceManager());
            }
            terrain();
            snapshot = report();
        }
        if (shot == TABS.length) {
            if (completed.get() == shot || ++ticks > 120) mc.stop();
            return;
        }
        int tab = TABS[shot];
        if (ticks == 0) {
            if (shot == 0) size(mc, 1500, 900);
            if (shot == 9) size(mc, 1100, 680);
            if (shot == 12) size(mc, 1500, 900);
            var view = new VillageOverviewScreen(snapshot, tab);
            mc.setScreen(view);
            if (shot >= 12)
                com.eli.townsfolk.client.screen.book.EveningPreview.tavern(view, shot == 13);
        }
        if (++ticks == 20) {
            String name = String.format(Locale.ROOT, "book-%02d-%s.png", shot, NAMES[tab]);
            Screenshot.grab(
                    mc.gameDirectory,
                    name,
                    mc.getMainRenderTarget(),
                    message -> {
                        Townsfolk.LOGGER.info("Preview screenshot: {}", message.getString());
                        completed.incrementAndGet();
                    });
            shot++;
            ticks = 0;
        }
    }

    private static void size(Minecraft mc, int width, int height) {
        // Window coordinates are in points on Retina displays. Capture the requested framebuffer
        // size.
        var window = mc.getWindow();
        double scale = (double) window.getWidth() / Math.max(1, window.getScreenWidth());
        window.setWindowed((int) Math.round(width / scale), (int) Math.round(height / scale));
        mc.options.guiScale().set(2);
        mc.resizeDisplay();
    }

    private record Site(BuildingType type, String name, int x, int z, int beds) {}

    private static final Site[] SITES = {
        new Site(BuildingType.TOWN_HALL, "", 0, -10, 2),
        new Site(BuildingType.HOUSE_MEDIUM, "Дом у дуба", -48, -38, 3),
        new Site(BuildingType.FARM, "Северная ферма", 44, 36, 0),
        new Site(BuildingType.FORGE, "", 0, -38, 0),
        new Site(BuildingType.SCHOOL, "", -24, -38, 0),
        new Site(BuildingType.MILL, "", 44, -38, 0),
        new Site(BuildingType.KITCHEN, "", 22, -10, 0),
        new Site(BuildingType.TAVERN, "Таверна у моря", -48, -10, 0),
        new Site(BuildingType.HOUSE_MEDIUM, "Южный дом", 0, 36, 3),
        new Site(BuildingType.HOUSE_MEDIUM, "Восточный дом", 44, -10, 3),
        new Site(BuildingType.HOUSE_LARGE, "Сосновый дом", -24, 36, 6),
        new Site(BuildingType.CHURCH, "", -48, 36, 0),
        new Site(BuildingType.GENERAL_STORE, "Лавка у площади", -24, -10, 0),
        new Site(BuildingType.SHEEPFOLD, "Овечий луг", -48, 14, 0),
        new Site(BuildingType.BARRACKS, "", 22, -38, 4)
    };

    private record Person(
            String name,
            boolean female,
            Profession role,
            int work,
            int home,
            int x,
            int z,
            String activity) {}

    private static final Person[] PEOPLE = {
        new Person("Алина Кузнецова", true, Profession.FARMER, 3, 2, -18, 0, "Идёт на ферму"),
        new Person("Иван Кузнецов", false, Profession.BLACKSMITH, 4, 2, 4, -35, "Куёт инструменты"),
        new Person("Маша Кузнецова", true, Profession.CHILD, 5, 2, -20, -35, "На уроке"),
        new Person("Павел Громов", false, Profession.MILLER, 6, 9, 47, -37, "Мелет муку"),
        new Person("Валерия Громова", true, Profession.CHEF, 7, 9, 25, -8, "Готовит обед"),
        new Person(
                "Эмма Морозова", true, Profession.TRADER, 1, 10, -8, -2, "Возвращается в ратушу"),
        new Person("Захар Морозов", false, Profession.UNEMPLOYED, 0, 10, 8, 0, "Ищет работу"),
        new Person("Илья Морозов", false, Profession.CHILD, 5, 10, -26, -35, "На уроке"),
        new Person("Дарья Белова", true, Profession.TEACHER, 5, 11, -26, -40, "Ведёт урок"),
        new Person("Данил Белов", false, Profession.TAVERN_KEEPER, 8, 11, -36, 0, "Идёт в таверну"),
        new Person(
                "Степан Волков",
                false,
                Profession.SHOPKEEPER,
                13,
                11,
                -24,
                -14,
                "Принимает товары"),
        new Person(
                "Софья Волкова",
                true,
                Profession.SHEPHERD,
                14,
                11,
                -45,
                15,
                "Ждёт воду для поилки"),
        new Person("Михаил Волков", false, Profession.GUARD, 15, 15, 20, 7, "Патрулирует площадь"),
        new Person("Андрей Ларин", false, Profession.PRIEST, 12, 11, -48, 42, "В церкви"),
        new Person("Агата Ларина", true, Profession.EXPLORER, 0, 11, -58, 7, "В экспедиции"),
        new Person("Семён Миронов", false, Profession.UNEMPLOYED, 0, 0, -12, -28, "Ищет жильё"),
        new Person("Вера Ларина", true, Profession.UNEMPLOYED, 0, 1, 3, -14, "Ждёт приглашения")
    };

    private static void terrain() {
        TerrainCache.session();
        for (int tx = -7; tx <= 7; tx++)
            for (int tz = -6; tz <= 6; tz++) {
                int[] pixels = new int[256];
                for (int i = 0; i < 256; i++)
                    pixels[i] = 0xff000000 | pixel(tx * 32 + i % 16 * 2, tz * 32 + i / 16 * 2);
                TerrainCache.tiles.put(new TerrainCache.Key(VILLAGE, tx, tz), pixels);
            }
    }

    private static int pixel(int x, int z) {
        int seed = Math.floorMod(x * 7321 + z * 6817 + x * z * 11, 47);
        double shore = Math.min(x + 66 + 7 * Math.sin(z * .09), 62 - z + 6 * Math.cos(x * .09));
        if (shore < 0) return shore < -6 ? 0x3271ad : 0x4498bd;
        if (shore < 3) return 0xddcf8f;
        for (Site s : SITES) {
            if (Math.abs(x - s.x) > 7 || Math.abs(z - s.z) > 6) continue;
            if (s.type == BuildingType.FARM) return x % 6 == 0 ? 0x947544 : 0xe7bd4c;
            if (s.type == BuildingType.SHEEPFOLD) return 0x9dae62;
            return z == s.z ? 0xe6b574 : z < s.z ? 0xac7549 : 0x7d4b32;
        }
        if (z == 0
                || z == -28
                || z == 46
                || Math.abs(x) <= 10 && Math.abs(z) <= 4
                || x >= -52
                        && x <= 46
                        && z >= -30
                        && z <= 46
                        && (x == -36 || x == -12 || x == 12 || x == 34 || x == 0 && z >= 0))
            return seed > 20 ? 0xd8bd7d : 0xdfc689;
        if (Math.floorMod(Math.floorDiv(x, 6) * 17 + Math.floorDiv(z, 6) * 7, 11) < 2)
            return seed > 24 ? 0x3f743e : 0x345d3d;
        return 0x749849 + (seed / 8) * 0x020301;
    }

    private static JsonObject object(Object... fields) {
        var row = new JsonObject();
        for (int i = 0; i < fields.length; i += 2) {
            String key = (String) fields[i];
            switch (fields[i + 1]) {
                case Number number -> row.addProperty(key, number);
                case Boolean flag -> row.addProperty(key, flag);
                case Component label -> row.add(key, Text.json(label));
                case JsonElement element -> row.add(key, element);
                default -> row.addProperty(key, fields[i + 1].toString());
            }
        }
        return row;
    }

    private static JsonArray rows(JsonElement... list) {
        var array = new JsonArray();
        for (var entry : list) array.add(entry);
        return array;
    }

    private static String id(int i) {
        return new UUID(0, i + 1).toString();
    }

    private static JsonArray item(int slot, Item item, int count) {
        return Text.row(
                slot, BuiltInRegistries.ITEM.getKey(item).toString(), count, item.getDescription());
    }

    private static JsonObject resident(int i) {
        Person p = PEOPLE[i];
        boolean absent = i == 14, problem = i == 11 || i == 15;
        String state =
                switch (i) {
                    case 0, 5, 9 -> "travel";
                    case 6, 16 -> "search";
                    case 11 -> "supplies";
                    case 12 -> "duty";
                    case 15 -> "no_bed";
                    default -> "work";
                };
        int age = i == 2 ? 8 : i == 7 ? 13 : i == 0 ? 96 : 38 + (37 * i) % 95;
        int wages = VillagePayroll.service(p.role) ? 760 : 0;
        int sales = p.role.keepsShop() ? 940 + i * 33 : 0;
        var person =
                object(
                        "id",
                        id(i),
                        "name",
                        p.name,
                        "profession",
                        p.role.key(),
                        "label",
                        p.role.displayName(p.female),
                        "x",
                        p.x,
                        "y",
                        68,
                        "z",
                        p.z,
                        "present",
                        !absent,
                        "female",
                        p.female,
                        "skin",
                        i % 4,
                        "expedition",
                        absent,
                        "age",
                        age,
                        "status",
                        Component.literal(p.activity),
                        "state",
                        state,
                        "problem",
                        problem,
                        "workType",
                        p.role.workplace == null ? "" : p.role.workplace.key(),
                        "pinned",
                        i == 0,
                        "income",
                        VillagePayroll.source(p.role),
                        "rate",
                        wages > 0 ? 75 : 0,
                        "sales",
                        sales,
                        "supplies",
                        sales / 4,
                        "wages",
                        wages,
                        "taxDue",
                        sales / 50,
                        "taxPaid",
                        sales / 10,
                        "earned",
                        wages + sales,
                        "paid",
                        wages + sales,
                        "debt",
                        0,
                        "pending",
                        0,
                        "home",
                        p.home != 0);
        if (p.role == Profession.GUARD) {
            person.addProperty("shift", "day");
            person.addProperty("captain", true);
            person.addProperty("onWatch", true);
        }
        if (p.home != 0) {
            Site home = SITES[p.home - 1];
            person.addProperty("dwelling", p.home);
            person.addProperty("bedX", home.x - 4 + 2 * (i % 3));
            person.addProperty("bedY", 68);
            person.addProperty("bedZ", home.z - 3 + i % 2);
        }
        if (p.work != 0) person.addProperty("work", p.work);
        if (i == 0 || i == 1) person.addProperty("spouse", id(1 - i));
        if (i == 5 || i == 6) person.addProperty("spouse", id(11 - i));
        if (i == 8 || i == 9) person.addProperty("spouse", id(17 - i));
        if (i == 2) {
            person.addProperty("mother", id(0));
            person.addProperty("father", id(1));
        }
        if (i == 7) {
            person.addProperty("mother", id(5));
            person.addProperty("father", id(6));
        }
        if (p.role == Profession.GUARD) person.addProperty("shift", "day");
        if (absent) return person;
        person.add("activity", Text.json(Component.literal(p.activity)));
        person.addProperty("hunger", 86 - i * 2);
        person.addProperty("purse", 742 + i * 28);
        person.addProperty("mood", 94 - i * 2);
        person.addProperty("hp", 200);
        person.addProperty("maxHp", 200);
        person.addProperty("health", 100);
        person.addProperty("plan", 0);
        person.add(
                "inventory",
                i == 0
                        ? rows(
                                item(0, Items.IRON_HOE, 1),
                                item(1, Items.WHEAT_SEEDS, 12),
                                item(2, Items.BREAD, 2),
                                item(4, Items.APPLE, 1))
                        : rows(item(0, Items.BREAD, 3)));
        person.add(
                "friends",
                rows(
                        Text.row(id((i + 4) % PEOPLE.length), 58),
                        Text.row(id((i + 8) % PEOPLE.length), 35)));
        if (i == 0) {
            person.addProperty("targetX", 44);
            person.addProperty("targetY", 68);
            person.addProperty("targetZ", 43);
            person.add(
                    "path",
                    rows(
                            Text.row(-18, 0),
                            Text.row(0, 0),
                            Text.row(34, 0),
                            Text.row(34, 46),
                            Text.row(44, 46),
                            Text.row(44, 43)));
        }
        return person;
    }

    private static void buildings(JsonObject overview) {
        var buildings = new JsonArray();
        var claims = new JsonArray();
        for (int i = 0; i < SITES.length; i++) {
            Site s = SITES[i];
            int x = s.x, z = s.z, used = 0, workers = 0;
            for (Person p : PEOPLE) {
                if (p.home == i + 1) used++;
                if (p.work == i + 1 && p.role != Profession.CHILD) workers++;
            }
            var b =
                    object(
                            "id",
                            i + 1,
                            "type",
                            s.type.key(),
                            "label",
                            s.type.displayName,
                            "customName",
                            s.name,
                            "x0",
                            x - 7,
                            "x1",
                            x + 7,
                            "z0",
                            z - 6,
                            "z1",
                            z + 6,
                            "doorX",
                            x,
                            "doorY",
                            68,
                            "doorZ",
                            z + 7,
                            "colour",
                            s.type.colour,
                            "manual",
                            true,
                            "loaded",
                            true,
                            "equipped",
                            true,
                            "areas",
                            rows(Text.row(x - 7, 68, z - 6, x + 7, 74, z + 6)),
                            "entrances",
                            rows(Text.row(x, 68, z + 7)),
                            "containers",
                            2,
                            "domestic",
                            s.beds > 0 ? 1 : 0,
                            "storageUsed",
                            6 + i,
                            "storageSlots",
                            54,
                            "stations",
                            1,
                            "bedUse",
                            BedUse.of(s.type).name().toLowerCase(Locale.ROOT),
                            "beds",
                            s.beds,
                            "used",
                            used,
                            "workers",
                            workers);
            if (s.type == BuildingType.FARM) b.addProperty("plots", 48);
            if (s.type.isVenue()) {
                b.add(
                        "venuePolicy",
                        new com.eli.townsfolk.village.hospitality.VenuePolicy(s.type).describe());
                b.addProperty("open", true);
                b.addProperty("places", 12);
                b.addProperty("occupied", 7);
                b.addProperty("beds", 3);
                b.addProperty("used", 1);
                b.add(
                        "tavern",
                        object(
                                "balance",
                                859,
                                "income",
                                430,
                                "purchases",
                                87,
                                "tips",
                                20,
                                "wages",
                                42,
                                "visits",
                                12,
                                "orders",
                                9,
                                "refusals",
                                1,
                                "conflicts",
                                1,
                                "banquetGuests",
                                6,
                                "nights",
                                1,
                                "reputation",
                                82,
                                "beer",
                                13,
                                "wine",
                                8,
                                "meals",
                                22,
                                "soft",
                                5));
            }
            if (s.type == BuildingType.SHEEPFOLD) {
                var flock =
                        object(
                                "animals",
                                8,
                                "adults",
                                5,
                                "young",
                                3,
                                "away",
                                0,
                                "animalLimit",
                                12,
                                "animalReserve",
                                4,
                                "breedAnimals",
                                true,
                                "buyAnimals",
                                false,
                                "sellAnimals",
                                true,
                                "fenced",
                                true,
                                "chest",
                                true,
                                "feeders",
                                1,
                                "rations",
                                10,
                                "drinkers",
                                1,
                                "water",
                                0);
                flock.entrySet().forEach(e -> b.add(e.getKey(), e.getValue()));
            }
            buildings.add(b);
            claims.add(Text.row(x - 7, z - 6, x + 7, z + 6));
        }
        overview.add("buildings", buildings);
        overview.add("claims", claims);
        JsonArray vacancies = new JsonArray();
        int open = 0;
        for (Person p : PEOPLE) {
            if (p.work == 0 || !p.role.assignable) continue;
            Site site = SITES[p.work - 1];
            int free =
                    switch (p.role) {
                        case FARMER, GUARD -> 2;
                        case CHEF -> 1;
                        default -> 0;
                    };
            int reserve = p.role == Profession.FARMER ? 1 : 0;
            open += free - reserve;
            int employee = java.util.Arrays.asList(PEOPLE).indexOf(p);
            vacancies.add(
                    object(
                            "building",
                            p.work,
                            "role",
                            p.role.ordinal(),
                            "profession",
                            p.role.displayName,
                            "name",
                            site.type.displayName,
                            "address",
                            site.x + ", 68, " + (site.z + 7),
                            "capacity",
                            1 + free,
                            "target",
                            1 + free,
                            "priority",
                            free > 0 ? 2 : 1,
                            "open",
                            free - reserve,
                            "reserved",
                            reserve,
                            "status",
                            "ready",
                            "employed",
                            Text.row(p.name),
                            "employeeIds",
                            Text.row(id(employee)),
                            "applicants",
                            reserve > 0 ? Text.row(PEOPLE[16].name) : new JsonArray(),
                            "applicantIds",
                            reserve > 0 ? Text.row(id(16)) : new JsonArray()));
        }
        overview.add(
                "hiring",
                object(
                        "enabled",
                        true,
                        "office",
                        true,
                        "candidates",
                        2,
                        "candidateIds",
                        Text.row(id(6), id(15)),
                        "rows",
                        vacancies,
                        "open",
                        open,
                        "reserved",
                        1));
    }

    private static JsonObject event(
            int day, String kind, int from, int until, String activity, String place) {
        return object(
                "day",
                day,
                "kind",
                kind,
                "start",
                from,
                "end",
                until,
                "time",
                VillageAgenda.time(from),
                "until",
                VillageAgenda.time(until),
                "title",
                Component.literal(activity),
                "place",
                Component.literal(place));
    }

    private static void dates(JsonObject overview) {
        JsonArray hours = new JsonArray();
        for (var slot : VillageAgenda.Slot.values())
            hours.add(Text.row(slot.defaults.start(), slot.defaults.end()));
        overview.add("hours", hours);
        overview.add("birthdayHours", Text.row(5500, 8000, 10000, 12500));
        overview.addProperty("dateTick", 11667);
        overview.addProperty("dateStalls", 3);
        var birthday =
                event(
                        TODAY,
                        "BIRTHDAY",
                        5500,
                        8000,
                        "День рождения Алины Кузнецовой",
                        "Дом у дуба");
        birthday.addProperty("resident", id(0));
        var dinner = event(TODAY, "BANQUET", 11000, 17000, "Именинный стол", "Таверна у моря");
        dinner.addProperty("site", 8L);
        overview.add(
                "todayEvents",
                rows(
                        event(TODAY, "MARKET", 3000, 8000, "Рыночный день", "Площадь"),
                        birthday,
                        event(
                                TODAY,
                                "TAVERN",
                                11000,
                                17000,
                                "Вечернее обслуживание",
                                "Таверна у моря"),
                        dinner));
        overview.add(
                "datePlans",
                rows(
                        event(
                                TODAY + 2,
                                "WEDDING",
                                2500,
                                6000,
                                "Свадьба Павла и Валерии",
                                "Церковь")));
        overview.add(
                "plans",
                rows(
                        rows(
                                Text.row(0, "Завтрак"),
                                Text.row(1000, "Работа"),
                                Text.row(5500, "День рождения"),
                                Text.row(6000, "Обед и разговоры"),
                                Text.row(8000, "Работа"),
                                Text.row(11000, "Свободное время"),
                                Text.row(13000, "Домой и спать"))));
    }

    private static JsonArray stock(Item item, int count) {
        return Text.row(
                item.getDescription(),
                count,
                count,
                BuiltInRegistries.ITEM.getKey(item).toString());
    }

    private static JsonObject store(int person, JsonArray stock) {
        Person p = PEOPLE[person];
        Site s = SITES[p.work - 1];
        return object(
                "id",
                p.work,
                "label",
                s.type.displayName,
                "customName",
                s.name,
                "x",
                s.x,
                "z",
                s.z + 7,
                "loaded",
                true,
                "owner",
                p.name,
                "public",
                false,
                "legacy",
                false,
                "stock",
                stock);
    }

    private static void accounts(JsonObject overview) {
        overview.add(
                "stores",
                rows(
                        store(
                                0,
                                rows(
                                        stock(Items.WHEAT, 182),
                                        stock(Items.POTATO, 73),
                                        stock(Items.CARROT, 48),
                                        stock(Items.BEETROOT, 37))),
                        store(
                                1,
                                rows(
                                        stock(Items.IRON_INGOT, 18),
                                        stock(Items.COAL, 52),
                                        stock(Items.IRON_AXE, 3),
                                        stock(Items.IRON_HOE, 6))),
                        store(
                                4,
                                rows(
                                        stock(Items.BREAD, 67),
                                        stock(Items.COOKED_CHICKEN, 36),
                                        stock(Items.BAKED_POTATO, 32))),
                        store(
                                10,
                                rows(
                                        stock(Items.APPLE, 38),
                                        stock(Items.BREAD, 21),
                                        stock(Items.LEATHER, 8),
                                        stock(Items.EGG, 48),
                                        stock(Items.MILK_BUCKET, 3)))));
        var days = new JsonArray();
        for (int i = 1; i < 30; i++) {
            days.add(
                    Text.row(
                            TODAY - 30 + i,
                            180 + i * 5,
                            i * 143 % 500,
                            0,
                            180 + i * 77 % 220,
                            i * 75 % 200,
                            24,
                            0,
                            0,
                            0));
        }
        var hours =
                rows(
                        Text.row(0, 30, 0, 0, 0, 0, 0, 0, 0, 0),
                        Text.row(1, 25, 0, 0, 110, 0, 0, 0, 0, 0),
                        Text.row(2, 54, 125, 0, 0, 20, 0, 0, 0, 0),
                        Text.row(3, 10, 0, 0, 45, 0, 12, 0, 0, 0),
                        Text.row(4, 40, 120, 0, 0, 0, 0, 0, 0, 0));
        // Deliberately keep historical rows at the old width to exercise both book formats.
        var lastHour = hours.get(4).getAsJsonArray();
        lastHour.add(22);
        lastHour.add(40);
        lastHour.add(68);
        days.add(Text.row(TODAY, 159, 245, 0, 155, 20, 12, 0, 0, 0, 22, 40, 68));
        overview.add("cashDays", days);
        overview.add("cashHours", hours);
        overview.add(
                "sales",
                rows(
                        Text.row(
                                TODAY,
                                PEOPLE[3].name,
                                PEOPLE[0].name,
                                Items.WHEAT.getDescription(),
                                16,
                                74,
                                "WORK"),
                        Text.row(
                                TODAY,
                                PEOPLE[5].name,
                                PEOPLE[4].name,
                                Items.BREAD.getDescription(),
                                2,
                                28,
                                "MEAL"),
                        Text.row(
                                TODAY - 1,
                                PEOPLE[6].name,
                                PEOPLE[10].name,
                                Items.APPLE.getDescription(),
                                3,
                                22,
                                "MEAL")));
    }

    public static String report() {
        var root =
                object(
                        "header",
                        Text.row(
                                "Моссмир",
                                TODAY,
                                Calendar.dayOfYear(TODAY) + 1,
                                Calendar.year(TODAY),
                                Calendar.weekdayName(TODAY),
                                PEOPLE.length,
                                1,
                                1000,
                                11000,
                                2,
                                42000,
                                VILLAGE.toString(),
                                true));
        for (String key : new String[] {"calendar", "people", "books", "justice"})
            root.add(key, new JsonArray());
        root.add(
                "cases",
                rows(
                        object(
                                "id",
                                id(25),
                                "accused",
                                id(6),
                                "name",
                                PEOPLE[6].name,
                                "crime",
                                "Дебош",
                                "state",
                                "В розыске",
                                "stateId",
                                "wanted",
                                "officerName",
                                PEOPLE[12].name,
                                "place",
                                SITES[7].name,
                                "day",
                                TODAY,
                                "damage",
                                40,
                                "repaid",
                                0,
                                "fine",
                                100,
                                "paid",
                                0,
                                "x",
                                -46,
                                "y",
                                68,
                                "z",
                                -7),
                        object(
                                "id",
                                id(26),
                                "accused",
                                id(16),
                                "name",
                                PEOPLE[16].name,
                                "crime",
                                "Неуплата долга",
                                "state",
                                "Отбывает срок",
                                "stateId",
                                "serving",
                                "judge",
                                "Александр Романов",
                                "place",
                                "Банк",
                                "day",
                                TODAY - 1,
                                "until",
                                TODAY + 1,
                                "served",
                                1,
                                "damage",
                                0,
                                "repaid",
                                0,
                                "fine",
                                0,
                                "paid",
                                0,
                                "x",
                                17,
                                "y",
                                68,
                                "z",
                                8)));
        var overview =
                object(
                        "population",
                        PEOPLE.length,
                        "present",
                        PEOPLE.length - 1,
                        "beds",
                        21,
                        "free",
                        5,
                        "hallX",
                        0,
                        "hallZ",
                        -10,
                        "canEditZones",
                        true,
                        "emblemDiscovery",
                        true,
                        "foodDays",
                        3.7,
                        "taxPercent",
                        10,
                        "publicCash",
                        42000,
                        "publicReserved",
                        1840,
                        "wageReserved",
                        320,
                        "payrollForecast",
                        375,
                        "taxesCollected",
                        2175,
                        "earningToday",
                        466,
                        "spendingToday",
                        255,
                        "cashStartHour",
                        0,
                        "moneyTracked",
                        true,
                        "debt",
                        0,
                        "unknown",
                        new JsonArray(),
                        "familyRequests",
                        new JsonArray());
        var people = new JsonArray();
        for (int i = 0; i < PEOPLE.length; i++) people.add(resident(i));
        overview.add("residents", people);
        overview.add(
                "couples",
                rows(
                        object("a", id(1), "b", id(0), "married", true, "home", 2),
                        object("a", id(3), "b", id(4), "married", false, "home", 9),
                        object("a", id(6), "b", id(5), "married", true, "home", 10),
                        object("a", id(9), "b", id(8), "married", true, "home", 11)));
        buildings(overview);
        dates(overview);
        accounts(overview);
        root.add(
                "history",
                rows(
                        Text.row(
                                TODAY,
                                "BIRTHDAY",
                                "Сегодня Алина Кузнецова празднует день рождения. Близкие соберутся у неё дома."),
                        Text.row(TODAY, "BUILDING", "На площади открылась лавка Степана Волкова."),
                        Text.row(TODAY, "NOTE", "В деревню прибыл странствующий торговец."),
                        Text.row(
                                TODAY - 1,
                                "WEDDING",
                                "Данил Белов и Дарья Белова сыграли свадьбу."),
                        Text.row(TODAY - 2, "BUILDING", "У реки появилась новая мельница."),
                        Text.row(
                                TODAY - 3,
                                "FESTIVAL",
                                "Весенняя ярмарка собрала жителей на площади."),
                        Text.row(TODAY - 4, "NOTE", "Агата Ларина отправилась в экспедицию."),
                        Text.row(TODAY - 8, "BIRTH", "В семье Кузнецовых родилась Маша.")));
        root.add("overview", overview);
        return root.toString();
    }
}
