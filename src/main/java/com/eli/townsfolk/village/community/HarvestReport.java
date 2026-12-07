package com.eli.townsfolk.village.community;

import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.logistics.LocalDeliveries;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Locale;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;

/** Read-only snapshot. Editing a field changes future sowing only. */
public final class HarvestReport {
    private HarvestReport() {}

    public static boolean configure(
            ServerLevel level, Building farm, long index, long mode, String seed) {
        if (farm == null
                || farm.type != BuildingType.FARM
                || index < 0
                || index >= farm.areas().size()
                || mode < 0
                || mode >= AgriculturalFields.Mode.values().length) return false;
        var choice = AgriculturalFields.Mode.values()[(int) mode];
        if (choice == AgriculturalFields.Mode.SINGLE
                ? AgriculturalFields.seed(seed) == null
                : !seed.isEmpty()) return false;
        farm.agriculture.set((int) index, choice, seed);
        // Selecting or leaving a rice paddy changes what counts as an empty bed.
        farm.scanY = Integer.MIN_VALUE;
        farm.stageBeds = null;
        return true;
    }

    public static void describe(
            ServerLevel level, Village village, Building building, JsonObject row) {
        switch (building.type) {
            case FARM -> {
                JsonArray fields = new JsonArray();
                var labels = building.surveyLabels(false);
                for (var section : AgriculturalFields.summary(level, village, building)) {
                    var rule = building.agriculture.get(section.index());
                    JsonObject part = new JsonObject();
                    part.addProperty("index", section.index());
                    if (labels.size() > section.index())
                        part.addProperty("name", labels.get(section.index()));
                    part.addProperty("mode", rule.mode().name().toLowerCase(Locale.ROOT));
                    part.addProperty("seed", rule.seedId());
                    part.addProperty("ripe", section.ripe());
                    part.addProperty("growing", section.growing());
                    part.addProperty("empty", section.empty());
                    part.addProperty("unsupported", section.unsupported());
                    part.addProperty("unloaded", section.unloaded());
                    if (section.problem() != null)
                        part.addProperty("problem", section.problem().toShortString());
                    var crops = new JsonObject();
                    section.crops().forEach(crops::addProperty);
                    part.add("crops", crops);
                    fields.add(part);
                }
                row.add("fields", fields);
                if (BuildingScanner.contentsLoaded(level, building))
                    row.addProperty(
                            "equipped",
                            !Shops.chests(level, building).isEmpty()
                                    && !building.workstations.isEmpty());
                row.addProperty("composters", building.composters.size());
            }
            case KITCHEN -> {
                row.addProperty("meals", Shops.count(level, building, VillageEconomy::meal));
                row.addProperty("goal", AgriculturalDemand.mealTarget(level, village, building));
            }
            case ORCHARD ->
                    row.addProperty(
                            "ripeFruit",
                            building.workstations.stream()
                                    .filter(p -> !Orchard.crop(level, building, p).isEmpty())
                                    .count());
            case MILL, BAKERY -> {
                row.addProperty("flour", Shops.count(level, building, AgriculturalDemand::flour));
                row.addProperty("bread", Shops.count(level, building, s -> s.is(Items.BREAD)));
                row.addProperty(
                        "feedStock",
                        Shops.count(level, building, s -> s.is(ModItems.MIXED_FEED.get())));
            }
            case BREWERY, VINEYARD, WINERY -> {
                row.addProperty("beerStock", Shops.count(level, building, DrinkProduction::beer));
                row.addProperty("wineStock", Shops.count(level, building, DrinkProduction::wine));
                if (building.type == BuildingType.WINERY && DrinkProduction.prefersWineStation()) {
                    int apples = 0, juice = 0;
                    for (var chest : Shops.chests(level, building)) {
                        apples += WorkSupplies.count(chest, s -> s.is(Items.APPLE));
                        juice += WorkSupplies.count(chest, DrinkProduction::juice);
                    }
                    row.addProperty("juice", juice);
                    row.addProperty("apples", apples);
                }
                row.addProperty(
                        "grapeStock", Shops.count(level, building, DrinkProduction::grapes));
            }
            default -> {}
        }
        boolean base = com.eli.townsfolk.entity.Profession.COURIER.worksAt(building.type);
        if (base) row.addProperty("courierRange", village.deliveries.range());
        var orders = new JsonArray();
        village.economy
                .orders(level)
                .forEach(
                        (buyer, quote) -> {
                            var assignment = village.farms.get(buyer);
                            boolean incoming =
                                    quote.purpose() == VillageEconomy.Purpose.WORK
                                            && assignment != null
                                            && assignment.building() == building.framePos.asLong();
                            var route = village.deliveries.reservation(buyer, quote);
                            var carrier =
                                    route == null
                                            ? null
                                            : village.deliveries.resident(level, route.carrier());
                            if (!incoming
                                    && quote.seller() != building
                                    && !(base
                                            && carrier != null
                                            && village.deliveries.stable(carrier) == building))
                                return;
                            var order = new JsonObject();
                            order.addProperty("incoming", incoming);
                            order.addProperty("product", AgriculturalDemand.id(quote.product()));
                            order.addProperty("quantity", quote.quantity());
                            order.addProperty("price", quote.unitPrice() * quote.quantity());
                            var customer = village.roster.get(buyer);
                            if (customer != null) order.addProperty("customer", customer.name);
                            if (route != null && carrier != null) {
                                route(
                                        order,
                                        carrier,
                                        quote.seller().framePos,
                                        route.destination(),
                                        route.blocks(),
                                        LocalDeliveries.fee(route.price()));
                                order.addProperty("priority", route.priority());
                                order.addProperty("toCollect", true);
                            } else if (incoming && quote.purpose() == VillageEconomy.Purpose.WORK) {
                                order.addProperty("self", true);
                                order.addProperty("from", quote.seller().framePos.asLong());
                                order.addProperty("to", building.framePos.asLong());
                            }
                            orders.add(order);
                        });
        for (var carrier : village.residents()) {
            if (carrier.services.parcels.isEmpty()) continue;
            boolean depot = base && village.deliveries.stable(carrier) == building;
            for (var parcel : carrier.services.parcels) {
                if (!depot
                        && !parcel.destination().equals(building.framePos)
                        && !building.framePos.equals(parcel.source())) continue;
                var order = new JsonObject();
                order.addProperty("enRoute", true);
                order.addProperty("product", AgriculturalDemand.id(parcel.goods()));
                order.addProperty("quantity", parcel.goods().getCount());
                order.addProperty("price", parcel.price());
                var buyer = village.roster.get(parcel.buyer());
                if (buyer != null) order.addProperty("customer", buyer.name);
                route(
                        order,
                        carrier,
                        parcel.source(),
                        parcel.destination(),
                        parcel.blocks(),
                        parcel.returning() ? 0 : LocalDeliveries.fee(parcel.price()));
                if (parcel.returning()) order.addProperty("returning", true);
                orders.add(order);
            }
        }
        for (var leg : village.deliveries.manifest()) {
            if (village.deliveries.resident(level, leg.courier()) != null) continue;
            var assignment = village.farms.get(leg.courier());
            if (!leg.from().equals(building.framePos)
                    && !leg.to().equals(building.framePos)
                    && !(base
                            && assignment != null
                            && assignment.building() == building.framePos.asLong())) continue;
            var order = new JsonObject();
            order.addProperty("remote", true);
            order.addProperty(
                    "remaining", Math.max(0, (leg.eta() - level.getGameTime() + 19) / 20));
            order.addProperty("enRoute", true);
            order.addProperty("product", leg.item());
            order.addProperty("quantity", leg.count());
            order.addProperty("price", leg.price());
            order.addProperty("fee", LocalDeliveries.fee(leg.price()));
            order.addProperty("from", leg.from().asLong());
            order.addProperty("to", leg.to().asLong());
            order.addProperty("blocks", leg.blocks());
            var customer = village.roster.get(leg.buyer());
            var courier = village.roster.get(leg.courier());
            if (customer != null) order.addProperty("customer", customer.name);
            if (courier != null) order.addProperty("carrier", courier.name);
            orders.add(order);
        }
        if (!orders.isEmpty()) row.add("orders", orders);
    }

    private static void route(
            JsonObject row,
            com.eli.townsfolk.entity.TownsfolkEntity carrier,
            net.minecraft.core.BlockPos from,
            net.minecraft.core.BlockPos to,
            int blocks,
            int fee) {
        row.addProperty("carrier", carrier.getFullName());
        row.addProperty("courier", carrier.getUUID().toString());
        row.addProperty("fee", fee);
        if (from != null) row.addProperty("from", from.asLong());
        row.addProperty("to", to.asLong());
        row.addProperty("blocks", blocks);
        row.addProperty(
                "load",
                carrier.services.parcels.stream().mapToInt(p -> p.goods().getCount()).sum());
        row.addProperty("capacity", carrier.courierCartId() >= 0 ? 32 : 16);
    }
}
