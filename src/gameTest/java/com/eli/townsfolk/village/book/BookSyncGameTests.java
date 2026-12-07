package com.eli.townsfolk.village.book;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.network.book.BookPage;
import com.eli.townsfolk.network.book.BookPatch;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.FamilyHousingGameTests;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class BookSyncGameTests {
    private static JsonObject find(JsonObject snapshot, UUID id) {
        for (var raw : snapshot.getAsJsonArray("residents")) {
            JsonObject row = raw.getAsJsonObject();
            if (id.toString().equals(row.get("id").getAsString())) return row;
        }
        throw new AssertionError("Missing resident " + id);
    }

    @GameTest(template = "service_test", batch = "book_pages")
    public static void switchingBookPagesAndProfilesRefreshesOnlyRequestedDetails(
            GameTestHelper h) {
        var s = new FamilyHousingGameTests.Scene(h, BuildingType.HOUSE_MEDIUM);
        var a = s.person(Profession.UNEMPLOYED, false);
        var b = s.person(Profession.UNEMPLOYED, true);
        a.inventory.setItem(0, new ItemStack(Items.CARROT, 3));
        var home = VillageOverview.build(h.getLevel(), s.v, false, BookPage.OVERVIEW);
        h.assertTrue(
                home.has("hiring") && home.has("todayEvents") && home.has("claims"),
                "Incomplete opening view");
        h.assertTrue(
                !home.has("stores") && !find(home, a.getUUID()).has("inventory"),
                "Opening a book sent private details for all tabs");
        var active = new BookPage(2, a.getUUID(), 0, true);
        var first = VillageOverview.build(h.getLevel(), s.v, false, active);
        var row = find(first, a.getUUID());
        h.assertTrue(
                row.has("friends") && row.has("plan") && !first.getAsJsonArray("plans").isEmpty(),
                "Detail missing");
        h.assertTrue(
                !find(first, b.getUUID()).has("inventory"),
                "Another resident's inventory leaked into the selected profile");
        a.inventory.setItem(0, new ItemStack(Items.CARROT, 6));
        var next = VillageOverview.build(h.getLevel(), s.v, false, active);
        var patch =
                JsonParser.parseString(BookPatch.changes(first, next).toString()).getAsJsonObject();
        var merged = BookPatch.apply(first, patch);
        h.assertTrue(next.equals(merged), "Delta did not reconstruct the profile");
        h.assertTrue(
                row.getAsJsonArray("inventory").get(0).getAsJsonArray().get(2).getAsInt() == 3,
                "Previous snapshot changed with the inventory");
        h.assertTrue(
                find(merged, a.getUUID())
                                .getAsJsonArray("inventory")
                                .get(0)
                                .getAsJsonArray()
                                .get(2)
                                .getAsInt()
                        == 6,
                "Stale stack count");
        var other =
                VillageOverview.build(
                        h.getLevel(), s.v, false, new BookPage(2, b.getUUID(), 0, true));
        h.assertTrue(
                find(other, b.getUUID()).has("inventory")
                        && !find(other, a.getUUID()).has("inventory"),
                "Old selection retained");
        var stores =
                VillageOverview.build(
                        h.getLevel(), s.v, false, new BookPage(4, BookPage.NONE, 0, false));
        h.assertTrue(
                stores.has("stores") && stores.has("foodDays") && !stores.has("residents"),
                "Stock request built resident profiles");
        var calendar =
                VillageOverview.build(
                        h.getLevel(), s.v, false, new BookPage(7, BookPage.NONE, 0, false));
        h.assertTrue(
                calendar.has("todayEvents") && !calendar.has("stores") && !calendar.has("sales"),
                "Calendar rebuilt the economy");
        s.finish();
    }
}
