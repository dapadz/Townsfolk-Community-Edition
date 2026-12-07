package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookSafety.*;
import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Stock in guard facilities, separate from equipment already issued to residents. */
final class BookSupplies {
    private record Stock(String label, String icon, int quantity) {}

    private record Store(long id, String label, String message, List<Stock> stock) {}

    private JsonObject source;
    private final List<Store> armouries = new ArrayList<>();
    private final List<Store> kitchens = new ArrayList<>();

    /**
     * Inventory tuples belong to a building, including when several buildings have the same name.
     */
    private void index(BookUi u) {
        if (source == u.data) return;
        source = u.data;
        armouries.clear();
        kitchens.clear();
        var stores = new HashMap<Long, JsonObject>();
        for (var store : u.rows("stores")) stores.put(store.get("id").getAsLong(), store);
        for (var site : u.rows("buildings")) {
            var type = BuildingType.byKey(str(site, "type"));
            if (type != BuildingType.ARMOURY
                    && type != BuildingType.BARRACKS
                    && type != BuildingType.GUARD_KITCHEN) continue;
            long id = site.get("id").getAsLong();
            var store = stores.get(id);
            var contents = new ArrayList<Stock>();
            String name = label(site) + " · " + n(site, "doorX") + ", " + n(site, "doorZ");
            String message =
                    !yes(site, "loaded")
                            ? BookDefense.t("order.unloaded")
                            : store == null ? text("noContainer") : text("emptyStore");
            if (yes(site, "loaded")) {
                for (var entry : array(store, "stock")) {
                    var row = entry.getAsJsonArray();
                    contents.add(
                            new Stock(
                                    component(row.get(0)),
                                    row.get(3).getAsString(),
                                    row.get(1).getAsInt()));
                }
            }
            var group = type == BuildingType.ARMOURY ? armouries : kitchens;
            group.add(new Store(id, name, message, contents));
        }
    }

    void draw(BookUi u, Box b) {
        index(u);
        int stock = (b.w() - 12) * 34 / 100;
        var left = new Box(b.x(), b.y(), stock, b.h());
        var center = new Box(left.right() + 6, b.y(), stock, b.h());
        var right = new Box(center.right() + 6, b.y(), b.right() - center.right() - 6, b.h());
        inventory(u, left, armouries, "armouries", "iron_sword", "needArmoury");
        inventory(u, center, kitchens, "provisions", "bread", "needBarracks");
        readiness(u, right);
    }

    private void inventory(
            BookUi u, Box box, List<Store> stores, String title, String icon, String help) {
        var area = card(u, box, text(title), icon, Integer.toString(stores.size()), null);
        if (stores.isEmpty()) {
            int y = area.y() + 5;
            for (var line :
                    u.font.split(
                            net.minecraft.network.chat.Component.literal(text(help)),
                            area.w() - 8)) {
                u.g.drawString(u.font, line, area.x() + 4, y, MUTED, false);
                y += 12;
            }
            u.button(
                    new Box(area.x(), y + 10, area.w(), 19),
                    VillageOverviewScreen.t("buildings").getString(),
                    false,
                    () -> u.tab(3));
            return;
        }
        int height = 0;
        for (var store : stores) height += 28 + 21 * Math.max(1, store.stock.size());
        int x = area.x(),
                y = area.y() - u.scroll("watchStock." + title, area, height),
                w = area.w() - 5;
        u.clip(area);
        for (var store : stores) {
            var site = new Box(x, y, w, 19);
            if (site.bottom() > area.y() && site.y() < area.bottom())
                u.button(site, store.label, false, () -> u.building(store.id));
            y += 22;
            if (store.stock.isEmpty()) {
                u.text(store.message, x + 4, y + 5, w - 8, MUTED);
                y += 21;
            }
            for (var item : store.stock) {
                if (y + 21 > area.y() && y < area.bottom()) {
                    u.item(item.icon, x + 3, y + 1, 16);
                    pair(u, new Box(x + 24, y, w - 29, 18), item.label, "×" + item.quantity, INK);
                }
                y += 21;
            }
            y += 6;
        }
        u.unclip();
    }

    private static void readiness(BookUi u, Box box) {
        var area =
                card(
                        u,
                        box,
                        text("issued"),
                        "shield",
                        text("guards"),
                        () -> u.screen.openSafety(GUARDS, ""));
        var data = defense(u);
        var roster = officers(u);
        int arrows = roster.stream().mapToInt(row -> n(row, "watchArrows")).sum();
        int unfed =
                (int)
                        array(data, "units").asList().stream()
                                .map(row -> row.getAsJsonObject())
                                .filter(
                                        row ->
                                                yes(row, "dog")
                                                        && row.has("fed")
                                                        && !yes(row, "fed"))
                                .count();
        int line = Math.clamp((area.h() - 99) / 5, 18, 26);
        int y = area.y() - u.scroll("watchIssued", area, 5 * line + 99),
                x = area.x(),
                w = area.w() - 5;
        u.clip(area);
        int[] counts = {n(data, "unarmed"), n(data, "missingArmor"), arrows, unfed};
        String[] labels = {"unarmed", "noArmor", "carriedArrows", "unfed"};
        for (int i = 0; i < counts.length; i++) {
            var row = new Box(x, y, w, line - 1);
            u.fill(row, DARK);
            boolean shortage = i == 2 ? yes(data, "lowAmmo") : counts[i] > 0;
            pair(
                    u,
                    row.inset(4),
                    text(labels[i]),
                    Integer.toString(counts[i]),
                    shortage ? GOLD : INK);
            y += line;
        }
        u.text(
                yes(data, "lowAmmo") ? BookDefense.t("ammo") : text("loadedOnly"),
                x,
                y + 5,
                w,
                yes(data, "lowAmmo") ? GOLD : MUTED);
        y += line + 6;
        u.text(text("restock"), x, y + 2, w, GOLD);
        y += 16;
        u.button(
                new Box(x, y, w, 19),
                VillageOverviewScreen.t("stocks").getString(),
                false,
                () -> u.tab(4));
        u.button(
                new Box(x, y + 24, w, 19),
                text("defenders"),
                false,
                () -> u.screen.openSafety(DEFENDERS, ""));
        u.button(
                new Box(x, y + 48, w, 19),
                VillageOverviewScreen.t("economy").getString(),
                false,
                () -> u.tab(5));
        u.unclip();
    }
}
