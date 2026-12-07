package com.eli.townsfolk.client.screen.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.client.screen.PanelUi;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.*;
import java.util.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Data and navigation specific to the village ledger. */
public final class BookUi extends PanelUi {
    final VillageOverviewScreen screen;
    final JsonObject root, data;
    final boolean governs;
    final String query;
    private final Map<String, List<JsonObject>> cache = new HashMap<>();

    BookUi(
            VillageOverviewScreen owner,
            GuiGraphics g,
            Font font,
            int mx,
            int my,
            Map<String, Integer> positions) {
        super(g, font, mx, my, positions, owner.scale, owner.controls::control);
        screen = owner;
        root = owner.root;
        data = owner.data;
        governs = owner.governs;
        query = owner.query();
    }

    static String word(String key, Object... args) {
        return tr("village.book." + key, args);
    }

    public static String str(JsonObject o, String key) {
        return o != null && o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    public static int n(JsonObject o, String key) {
        return o != null && o.has(key) ? o.get(key).getAsInt() : 0;
    }

    public static boolean yes(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).getAsBoolean();
    }

    public static String component(JsonElement e) {
        return e == null || e.isJsonNull()
                ? ""
                : e.isJsonPrimitive() ? e.getAsString() : Text.fromJson(e).getString();
    }

    public static String label(JsonObject o) {
        return o == null
                ? ""
                : str(o, "customName").isEmpty() ? component(o.get("label")) : str(o, "customName");
    }

    public static JsonArray array(JsonObject o, String key) {
        return o != null && o.has(key) ? o.getAsJsonArray(key) : new JsonArray();
    }

    List<JsonObject> rows(String key) {
        return cache.computeIfAbsent(
                key,
                k -> array(data, k).asList().stream().map(JsonElement::getAsJsonObject).toList());
    }

    JsonObject person(String id) {
        return rows("residents").stream()
                .filter(o -> id.equals(str(o, "id")))
                .findFirst()
                .orElse(null);
    }

    JsonObject place(long id) {
        return rows("buildings").stream()
                .filter(o -> o.get("id").getAsLong() == id)
                .findFirst()
                .orElse(null);
    }

    void face(JsonObject o, int x, int y, int size) {
        var skin =
                Townsfolk.id(
                        "textures/entity/townsfolk/base_"
                                + (yes(o, "female") ? "female" : "male")
                                + "_"
                                + Math.floorMod(n(o, "skin"), 4)
                                + ".png");
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(size / 10f, size / 10f, 1);
        g.blit(skin, 1, 0, 8, 8, 8, 10, 64, 64);
        g.blit(skin, 4, 7, 2, 22, 2, 4, 64, 64);
        pose.popPose();
    }

    void emblem(JsonObject o, int x, int y, int size) {
        emblem(BuildingType.byKey(str(o, "type")), x, y, size);
    }

    void search(Box b) {
        screen.searchAt(b);
    }

    void clearSearch() {
        screen.clearSearch();
    }

    void resident(String id) {
        screen.openResident(id);
    }

    void building(long id) {
        screen.openBuilding(id);
    }

    void tab(int next) {
        screen.openTab(next);
    }

    void send(String action, UUID subject, long value) {
        screen.send(action, subject, value);
    }

    void hours() {
        screen.chooseHours();
    }

    void openPen() {
        screen.openPen();
    }

    void hiring(long building) {
        screen.openHiring(building);
    }

    void focus() {
        screen.focusSelection();
    }

    void miniMap(Box b) {
        screen.miniMap(this, b);
    }

    void news(int index) {
        screen.openNews(index);
    }

    void families() {
        screen.families();
    }

    void rename() {
        screen.rename();
    }
}
