package com.eli.townsfolk.village.building;

import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;

/** Stable building kinds used by emblems, workplace matching and saved records. */
public enum BuildingType {
    TOWN_HALL(Text.t("text.townsfolk.buildingtype.town_hall.8af861"), 2, true, 80, 12098364),
    HOUSE_SMALL(Text.t("text.townsfolk.buildingtype.small_house.930655"), 1, true, 16, 12876363),
    HOUSE_MEDIUM(Text.t("text.townsfolk.buildingtype.medium_house.0091b2"), 3, true, 24, 12876363),
    HOUSE_LARGE(Text.t("text.townsfolk.buildingtype.large_house.216358"), 6, true, 32, 12876363),
    FARM(Text.t("text.townsfolk.buildingtype.farm.c3215b"), 0, false, 16, 7185229),
    LUMBERYARD(Text.t("text.townsfolk.buildingtype.lumberyard.608c38"), 0, false, 28, 9132587),
    BUTCHERY(Text.t("text.townsfolk.buildingtype.butchery.cf024a"), 0, true, 48, 11747388),
    MINE(Text.t("text.townsfolk.buildingtype.mine.d42af7"), 0, false, 8, 7237230),
    TAVERN(Text.t("text.townsfolk.buildingtype.tavern.ac0c0b"), 0, true, 30, 10907694),
    STORAGE(Text.t("text.townsfolk.buildingtype.storage.9e092d"), 0, true, 20, 13738331),
    FORGE(Text.t("text.townsfolk.buildingtype.forge.3ab11b"), 0, true, 20, 5000277),
    ARMOURY(Text.t("text.townsfolk.buildingtype.armoury.6a53d5"), 0, true, 20, 7109257),
    BARRACKS(Text.t("text.townsfolk.buildingtype.barracks.0e8fc3"), 4, true, 24, 4873610),
    SCHOOL(Text.t("text.townsfolk.buildingtype.school.f2f3d6"), 0, true, 30, 6000601),
    CHURCH(Text.t("text.townsfolk.buildingtype.church.e72e88"), 0, true, 30, 15129792),
    GUARD_POST(Text.t("text.townsfolk.buildingtype.guard_post.396e99"), 0, false, 8, 9082790),
    PET_PASTURE(Text.t("text.townsfolk.buildingtype.pet_pasture.7009d9"), 0, false, 14, 13208171),
    STABLE(Text.t("text.townsfolk.buildingtype.stable.d96e5b"), 0, false, 16, 9200185),
    LIBRARY(Text.t("text.townsfolk.buildingtype.library.b8100f"), 0, true, 20, 8150195),
    KITCHEN(Text.t("text.townsfolk.buildingtype.kitchen.018618"), 0, true, 20, 14257210),
    DOCK(Text.t("text.townsfolk.buildingtype.dock.e8b5cb"), 0, false, 14, 4098472),
    COWSHED(Text.t("village.building.cowshed"), 0, false, 16, 10338138),
    JAIL(Text.t("text.townsfolk.buildingtype.jail.e7655f"), 0, true, 20, 5921378),
    WORKSHOP(Text.t("text.townsfolk.buildingtype.workshop.13b8fe"), 0, true, 20, 11565729),
    GRAVEYARD(Text.t("text.townsfolk.buildingtype.graveyard.efa416"), 0, false, 20, 8026736),
    HOSPITAL(Text.t("text.townsfolk.building.hospital"), 0, true, 20, 14606046),
    HERBALIST_HUT(Text.t("text.townsfolk.building.herbalist_hut"), 0, true, 16, 7509834),
    APIARY(Text.t("text.townsfolk.building.apiary"), 0, false, 16, 15120186),
    TAILOR_SHOP(Text.t("text.townsfolk.building.tailor_shop"), 0, true, 16, 7186106),
    MILL(Text.t("text.townsfolk.building.mill"), 0, true, 20, 13942661),
    JEWELRY_SHOP(Text.t("text.townsfolk.building.jewelry_shop"), 0, true, 16, 3776412),
    GENERAL_STORE(Text.t("text.townsfolk.building.general_store"), 0, true, 20, 10972488),
    BANK(Text.t("text.townsfolk.building.bank"), 0, true, 20, 12823627),
    VINEYARD(Text.t("text.townsfolk.building.vineyard"), 0, false, 20, 7883914),
    FIRE_STATION(Text.t("text.townsfolk.building.fire_station"), 0, true, 20, 11947068),
    HUNTER_HUT(Text.t("text.townsfolk.building.hunter_hut"), 0, true, 16, 6519874),
    CHICKEN_COOP(Text.t("village.building.chicken_coop"), 0, false, 16, 14926157),
    PARK(Text.t("village.building.park"), 0, false, 16, 5617762),
    TOOL_WORKSHOP(Text.t("village.building.tool_workshop"), 0, true, 18, 8144464),
    ARMORER_SHOP(Text.t("village.building.armorer_shop"), 0, true, 18, 7097969),
    BREWERY(Text.t("village.building.brewery"), 0, false, 16, 11308859),
    FLOWER_GARDEN(Text.t("village.building.flower_garden"), 0, false, 16, 13139843),
    GUARD_KITCHEN(Text.t("village.building.guard_kitchen"), 0, true, 20, 0xAD784C),
    BATHHOUSE(Text.t("village.building.bathhouse"), 0, true, 20, 0x4DAA9A),
    SHEEPFOLD(Text.t("village.building.sheepfold"), 0, false, 16, 0xECE2CE),
    PIGSTY(Text.t("village.building.pigsty"), 0, false, 16, 0xED9581),
    RABBITRY(Text.t("village.building.rabbitry"), 0, false, 14, 0xBE9764),
    GOAT_PEN(Text.t("village.building.goat_pen"), 0, false, 16, 0xC2BCA6),
    CHEESE_DAIRY(Text.t("village.building.cheese_dairy"), 0, true, 16, 0xF9BF45),
    ORCHARD(Text.t("village.building.orchard"), 0, false, 20, 0x84B346),
    BAKERY(Text.t("village.building.bakery"), 0, true, 16, 0xD49848),
    WINERY(Text.t("village.building.winery"), 0, true, 20, 0x9E5172),
    PUB(Text.t("village.building.pub"), 0, true, 24, 0xD19043),
    WINE_HOUSE(Text.t("village.building.wine_house"), 0, true, 24, 0xAE527A),
    FAMILY_INN(Text.t("village.building.family_inn"), 0, true, 24, 0x80AF69),
    INN(Text.t("village.building.inn"), 0, true, 30, 0x6199CC),
    COURT(Text.t("village.building.court"), 0, true, 24, 0xAF8F61),
    TOWN_SQUARE(Text.t("village.building.town_square"), 0, false, 24, 0xC6BC9E),
    APARTMENT_BLOCK(Text.t("village.building.apartment_block"), 0, true, 48, 0x94C7CA),
    COURIER_YARD(Text.t("village.building.courier_yard"), 0, false, 14, 0x347D7A);

    public boolean isVenue() {
        return this == TAVERN
                || this == PUB
                || this == WINE_HOUSE
                || this == FAMILY_INN
                || this == INN;
    }

    public boolean hasLodging() {
        return this == TAVERN || this == INN;
    }

    public final Component displayName;
    public final int maxBeds;
    public final boolean enclosed;
    public final int radius;
    public final int colour;

    BuildingType(Component displayName, int maxBeds, boolean enclosed, int radius, int colour) {
        this.displayName = displayName;
        this.maxBeds = maxBeds;
        this.enclosed = enclosed;
        this.radius = radius;
        this.colour = colour;
    }

    public String key() {
        return this.name().toLowerCase();
    }

    public boolean isHousing() {
        return this.maxBeds > 0;
    }

    public static BuildingType byKey(String text) {
        for (BuildingType buildingType : values()) {
            if (buildingType.key().equals(text)) {
                return buildingType;
            }
        }

        return null;
    }
}
