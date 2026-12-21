package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookBuildings.*;
import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.PenSettings;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.Consumer;

/** Farm reports and pen controls. Draft edits stay with the selected building until confirmed. */
final class BookAgriculture {
    private BookAgriculture() {}

    private static String cropName(String id) {
        var key = net.minecraft.resources.ResourceLocation.tryParse(id);
        if (key == null) return id;
        return net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getOptional(key)
                .map(item -> item.getDescription().getString())
                .orElse(id);
    }

    private static String harvestText(String key, Object... args) {
        return tr("village.harvest." + key, args);
    }

    static void harvest(Column c, JsonObject place) {
        var u = c.u;
        if (yes(place, "loaded")) {
            if (place.has("meals"))
                c.line(harvestText("meals", n(place, "meals"), n(place, "goal")), INK);
            if (place.has("ripeFruit")) c.line(harvestText("fruit", n(place, "ripeFruit")), GREEN);
            if (place.has("flour"))
                c.line(
                        harvestText(
                                "baking",
                                n(place, "flour"),
                                n(place, "bread"),
                                n(place, "feedStock")),
                        INK);
            if (place.has("juice"))
                c.line(harvestText("press", n(place, "apples"), n(place, "juice")), INK);
            if (place.has("beerStock"))
                c.line(
                        harvestText(
                                "drinks",
                                n(place, "grapeStock"),
                                n(place, "wineStock"),
                                n(place, "beerStock")),
                        INK);
        }
        if (place.has("courierRange")) {
            int range = n(place, "courierRange");
            var type = BuildingType.byKey(str(place, "type"));
            c.heading(tr("village.courier.title"));
            c.step(
                    tr("village.courier.range", range),
                    range,
                    1,
                    256,
                    next -> u.send("courier_range", new UUID(type.ordinal(), next), id(place)));
        }
        if (place.has("orders")) {
            var listed = new java.util.HashSet<String>();
            c.heading(harvestText("orders"));
            for (var raw : array(place, "orders")) {
                var order = raw.getAsJsonObject();
                if (yes(order, "returning"))
                    c.line(
                            tr(
                                    "village.courier.containers",
                                    cropName(str(order, "product")),
                                    n(order, "quantity")),
                            GREEN);
                else
                    c.line(
                            harvestText(
                                    yes(order, "enRoute")
                                            ? "route"
                                            : yes(order, "incoming") ? "buy" : "sell",
                                    cropName(str(order, "product")),
                                    n(order, "quantity"),
                                    n(order, "price"),
                                    str(order, "customer")),
                            CYAN);
                if (yes(order, "self")) c.line(tr("village.courier.local"), MUTED);
                if (yes(order, "toCollect")) c.line(tr("village.courier.reserved"), MUTED);
                if (order.has("carrier"))
                    c.line(harvestText("carrier", str(order, "carrier"), n(order, "fee")), GOLD);
                if (order.has("from") && order.has("to")) {
                    var from = u.place(order.get("from").getAsLong());
                    var to = u.place(order.get("to").getAsLong());
                    if (from != null && to != null)
                        c.line(
                                order.has("blocks")
                                        ? tr(
                                                "village.courier.distance",
                                                label(from),
                                                label(to),
                                                n(order, "blocks"))
                                        : tr("village.courier.stops", label(from), label(to)),
                                INK);
                }
                if (n(order, "priority") > 0)
                    c.line(
                            tr(
                                    n(order, "priority") == 2
                                            ? "village.courier.urgent"
                                            : "village.courier.fresh"),
                            GREEN);
                if (yes(order, "remote"))
                    c.line(
                            n(order, "remaining") > 0
                                    ? tr("village.courier.eta", n(order, "remaining"))
                                    : tr("village.courier.remote"),
                            MUTED);
                if (order.has("courier") && listed.add(str(order, "courier"))) {
                    c.line(
                            tr("village.courier.load", n(order, "load"), n(order, "capacity")),
                            MUTED);
                    var person = u.person(str(order, "courier"));
                    if (person != null)
                        c.add(
                                21,
                                r ->
                                        u.button(
                                                new Box(r.x(), r.y(), r.w(), 18),
                                                tr("village.courier.route"),
                                                false,
                                                () -> {
                                                    u.screen.expandMap(person);
                                                    u.screen.requestRoute();
                                                }));
                }
            }
        }
        if (!place.has("fields")) return;
        c.line(harvestText("compost", n(place, "composters")), MUTED);
        for (var raw : array(place, "fields")) {
            var field = raw.getAsJsonObject();
            int i = n(field, "index");
            c.heading(
                    str(field, "name").isBlank() ? harvestText("plot", i + 1) : str(field, "name"));
            c.line(
                    harvestText("counts", n(field, "ripe"), n(field, "growing"), n(field, "empty")),
                    n(field, "ripe") > 0 ? GREEN : INK);
            if (n(field, "unsupported") + n(field, "unloaded") > 0)
                c.line(
                        harvestText(
                                "problems",
                                n(field, "unsupported"),
                                n(field, "unloaded"),
                                str(field, "problem")),
                        GOLD);
            else if (field.has("problem"))
                c.line(harvestText("check", str(field, "problem")), GOLD);
            var crops = new ArrayList<String>();
            field.getAsJsonObject("crops")
                    .entrySet()
                    .forEach(
                            e -> crops.add(cropName(e.getKey()) + " × " + e.getValue().getAsInt()));
            if (!crops.isEmpty()) c.line(String.join(" · ", crops), MUTED);
            String mode = harvestText("mode." + str(field, "mode"));
            if (!str(field, "seed").isEmpty()) c.line(cropName(str(field, "seed")), CYAN);
            c.add(
                    21,
                    r ->
                            u.button(
                                    new Box(r.x(), r.y(), r.w(), 18),
                                    mode,
                                    false,
                                    u.governs
                                            ? () ->
                                                    u.screen.chooseField(
                                                            place.get("id").getAsLong(), i)
                                            : null));
        }
    }

    static void holding(Column c, JsonObject b, BuildingType type, Pen draft, Consumer<Pen> edit) {
        var u = c.u;
        if (b.has("animals")) {
            c.line(pen("count", n(b, "animals"), n(b, "adults"), n(b, "young")), INK);
            c.line(
                    pen(
                            "equipment",
                            pen(yes(b, "fenced") ? "yes" : "no"),
                            pen(yes(b, "chest") ? "yes" : "no")),
                    MUTED);
            if (n(b, "away") > 0) c.line(pen("away", n(b, "away")), GOLD);
            if (b.has("feeders")) {
                c.line(
                        pen(
                                "supply",
                                n(b, "feeders"),
                                n(b, "rations"),
                                n(b, "drinkers"),
                                n(b, "water")),
                        CYAN);
                if (n(b, "drinkers") > 0 && n(b, "water") == 0) c.line(t("dry"), RED);
                c.line(tr("village.herd.readiness", n(b, "wells"), n(b, "todayFed")), INK);
                if (type == BuildingType.CHICKEN_COOP)
                    c.line(pen("housed", n(b, "housed"), n(b, "coopEggs")), MUTED);
            } else c.line(pen("hand"), MUTED);
            if (b.has("flock"))
                c.line(ui("coop_stock", n(b, "flock"), n(b, "feed"), n(b, "eggs")), INK);
        }
        var original =
                new Pen(
                        n(b, "animalLimit"),
                        n(b, "animalReserve"),
                        yes(b, "breedAnimals"),
                        yes(b, "buyAnimals"),
                        yes(b, "sellAnimals"),
                        yes(b, "produceMilk"));
        var p = draft == null || !u.governs ? original : draft;
        boolean sells = PenSettings.sells(type), milk = PenSettings.dairy(type);
        c.heading(t("pen"));
        if (b.has("cats")) {
            c.line(pen("pets", n(b, "cats"), n(b, "wolves")), CYAN);
            c.line(pen("petFood"), MUTED);
        }
        c.step(
                pen("limit", p.limit()),
                p.limit(),
                2,
                256,
                value ->
                        edit.accept(
                                new Pen(
                                        value,
                                        Math.min(p.reserve(), value),
                                        p.breed(),
                                        p.buy(),
                                        p.sell(),
                                        p.milk())));
        if (sells)
            c.step(
                    pen("reserve", p.reserve()),
                    p.reserve(),
                    2,
                    p.limit(),
                    value ->
                            edit.accept(
                                    new Pen(
                                            p.limit(), value, p.breed(), p.buy(), p.sell(),
                                            p.milk())));
        else c.line(pen("no_sale"), MUTED);
        c.add(
                20,
                row -> {
                    toggle(
                            u,
                            part(row, 0, 2),
                            "breed",
                            p.breed(),
                            () ->
                                    edit.accept(
                                            new Pen(
                                                    p.limit(),
                                                    p.reserve(),
                                                    !p.breed(),
                                                    p.buy(),
                                                    p.sell(),
                                                    p.milk())));
                    toggle(
                            u,
                            part(row, 1, 2),
                            "buy",
                            p.buy(),
                            () ->
                                    edit.accept(
                                            new Pen(
                                                    p.limit(),
                                                    p.reserve(),
                                                    p.breed(),
                                                    !p.buy(),
                                                    p.sell(),
                                                    p.milk())));
                });
        if (sells || milk)
            c.add(
                    20,
                    row -> {
                        if (sells)
                            toggle(
                                    u,
                                    part(row, 0, milk ? 2 : 1),
                                    type == BuildingType.PET_PASTURE ? "pets" : "sell",
                                    p.sell(),
                                    () ->
                                            edit.accept(
                                                    new Pen(
                                                            p.limit(),
                                                            p.reserve(),
                                                            p.breed(),
                                                            p.buy(),
                                                            !p.sell(),
                                                            p.milk())));
                        if (milk)
                            toggle(
                                    u,
                                    part(row, sells ? 1 : 0, sells ? 2 : 1),
                                    "milk",
                                    p.milk(),
                                    () ->
                                            edit.accept(
                                                    new Pen(
                                                            p.limit(),
                                                            p.reserve(),
                                                            p.breed(),
                                                            p.buy(),
                                                            p.sell(),
                                                            !p.milk())));
                    });
        if (p.sell() && p.equals(original) && b.has("saleReason")) {
            c.line(
                    tr(
                            "village.herd.outlet",
                            n(b, "herdTarget"),
                            n(b, "liveExports"),
                            n(b, "exportQuota")),
                    CYAN);
            c.line(tr("village.herd.sale." + str(b, "saleReason")), INK);
        }
        if (n(b, "animals") > p.limit())
            c.line(tr("village.herd.over", n(b, "animals") - p.limit()), GOLD);
        if (!p.equals(original))
            c.confirm(
                    () -> {
                        u.send(
                                "pen_settings",
                                PenSettings.encode(
                                        type,
                                        p.limit(),
                                        p.reserve(),
                                        p.breed(),
                                        p.buy(),
                                        p.sell(),
                                        p.milk()),
                                id(b));
                        edit.accept(null);
                    },
                    () -> edit.accept(null));
    }

    private static void toggle(BookUi u, Box b, String key, boolean value, Runnable onClick) {
        u.button(b, pen(key, pen(value ? "on" : "off")), value, u.governs ? onClick : null);
        u.tip(b, pen(key + "_help"));
    }
}
