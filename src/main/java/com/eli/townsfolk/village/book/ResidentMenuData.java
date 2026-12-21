package com.eli.townsfolk.village.book;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.network.book.VillageActionPayload;
import com.eli.townsfolk.network.book.VillageViewPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingLevels;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.family.ManualHousing;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * A nearby interaction is scoped to one live entity. The ledger can also inspect absent residents.
 */
public final class ResidentMenuData {
    private static final UUID NEARBY = new UUID(0, 0);

    private ResidentMenuData() {}

    public static void handle(ServerPlayer player, VillageActionPayload request) {
        ServerLevel level = player.serverLevel();
        boolean profile = request.action().equals("profile");
        String timer = "townsfolk_menu_" + request.action();
        long tick = level.getGameTime();
        long elapsed = tick - player.getPersistentData().getLong(timer);
        if (player.getPersistentData().contains(timer)
                && elapsed >= 0
                && elapsed < (profile ? 16 : 4)) return;
        player.getPersistentData().putLong(timer, tick);

        Village village = null;
        UUID id = request.resident();
        if (NEARBY.equals(request.village())) {
            if (level.getEntity(id) instanceof TownsfolkEntity folk
                    && folk.isAlive()
                    && player.distanceToSqr(folk) <= 32 * 32) village = folk.getVillage();
        } else if (!profile
                && (player.getMainHandItem().is(ModItems.VILLAGE_LEDGER.get())
                        || player.getOffhandItem().is(ModItems.VILLAGE_LEDGER.get()))) {
            village = VillageManager.get(level).byId(request.village());
        }

        ResidentRecord person = village == null ? null : village.roster.get(id);
        boolean governs =
                person != null
                        && village.mayGovern(player)
                        && village.isInside(player.blockPosition());
        JsonObject reply;
        if (profile) {
            if (person == null) return;
            reply = profile(level, village, person, governs);
            if (level.getEntity(id) instanceof TownsfolkEntity speaker)
                reply.getAsJsonObject("resident")
                        .addProperty("regard", speaker.regard(player.getUUID()));
        } else if (!governs) {
            reply = new JsonObject();
            reply.addProperty("residentMenu", "homes");
            reply.add("message", Text.json(Text.t("village.housing.denied")));
        } else {
            Component result =
                    switch (request.action()) {
                        case "set_home" ->
                                ManualHousing.assign(level, village, id, request.building());
                        case "auto_home" -> ManualHousing.assign(level, village, id, null);
                        default -> null;
                    };
            reply = homes(level, village, person);
            if (result != null) reply.add("message", Text.json(result));
        }
        reply.addProperty("subject", id.toString());
        reply.addProperty("context", request.village().toString());
        VillageViewPayload.send(player, reply.toString(), false);
    }

    static JsonObject profile(
            ServerLevel level, Village village, ResidentRecord person, boolean governs) {
        var home = village.homeOf(person.id);
        var work = village.hiring.workplace(person, home);
        var row =
                VillageOverview.person(level, village, person, home, work, village.captain(), null);
        if (!governs)
            for (String key :
                    Set.of(
                            "savings",
                            "totalSavings",
                            "loan",
                            "sales",
                            "supplies",
                            "wages",
                            "taxDue",
                            "taxPaid",
                            "familyCash",
                            "paid",
                            "debt",
                            "pending",
                            "earned",
                            "served",
                            "criminalTerms",
                            "automatic")) row.remove(key);
        row.addProperty("canMove", governs);
        address(row, "home", home);
        address(row, "work", work);
        if (row.has("school"))
            address(row, "school", village.buildings.get(row.get("school").getAsLong()));
        JsonArray relatives = new JsonArray();
        UUID guardian = village.historyFamily.guardian(person.id);
        for (ResidentRecord other : village.roster.values()) {
            if (other.id.equals(person.spouse)
                    || other.id.equals(person.mother)
                    || other.id.equals(person.father)
                    || other.id.equals(guardian)
                    || person.id.equals(other.mother)
                    || person.id.equals(other.father)
                    || person.id.equals(village.historyFamily.guardian(other.id)))
                relatives.add(other.name);
        }
        row.add("familyNames", relatives);
        if (governs) {
            var status = village.families.status(person.id);
            if (!Text.isEmpty(status)) row.add("familyStatus", Text.json(status));
        }
        if (village.families.engaged(person.id)) {
            var partner = village.roster.get(village.families.partner(person.id));
            if (partner != null) row.addProperty("partnerName", partner.name);
        }
        JsonObject reply = new JsonObject();
        reply.addProperty("residentMenu", "profile");
        reply.add("resident", row);
        return reply;
    }

    private static void address(JsonObject row, String prefix, Building building) {
        if (building == null) return;
        row.addProperty(prefix + "Name", building.customName());
        row.addProperty(prefix + "Type", building.type.key());
        row.addProperty(prefix + "X", building.doorPos.getX());
        row.addProperty(prefix + "Y", building.doorPos.getY());
        row.addProperty(prefix + "Z", building.doorPos.getZ());
        if (prefix.equals("home") && building.isApartment())
            row.addProperty("flatNumber", building.flatNumber);
    }

    static JsonObject homes(ServerLevel level, Village village, ResidentRecord person) {
        var result = new JsonObject();
        result.addProperty("residentMenu", "homes");
        JsonArray buildings = new JsonArray();
        var housing = new ManualHousing(level, village);
        for (Building site : village.buildings.values()) {
            if (!BedUse.of(site.type).permitsHome(null)) continue;
            var beds =
                    site.beds.stream()
                            .distinct()
                            .filter(p -> BedUse.owns(village, site, p))
                            .toList();
            if (beds.isEmpty() && !Village.isFamilyHome(site.type)) continue;
            JsonObject row = new JsonObject();
            row.addProperty("id", site.framePos.asLong());
            row.addProperty("type", site.type.key());
            row.add("label", Text.json(site.type.displayName));
            row.addProperty("customName", site.customName());
            row.addProperty("loaded", BuildingScanner.contentsLoaded(level, site));
            row.addProperty("door", site.doorPos.toShortString());
            BuildingLevels.describe(village, site, row);
            row.remove("fixtures");
            if (site.complex != null) row.addProperty("blockName", site.complex.customName());
            housing.describe(site, beds, row);
            buildings.add(row);
        }
        var resident = new JsonObject();
        resident.addProperty("id", person.id.toString());
        resident.addProperty("name", person.name);
        var current = village.homeOf(person.id);
        if (current != null) resident.addProperty("dwelling", current.framePos.asLong());
        housing.describe(person, current, resident);
        result.add("resident", resident);
        result.add("buildings", buildings);
        return result;
    }
}
