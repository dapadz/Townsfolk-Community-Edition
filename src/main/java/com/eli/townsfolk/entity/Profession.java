package com.eli.townsfolk.entity;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Stable job identifiers shared by contracts, saved residents, work goals and the village book. */
public enum Profession {
    UNEMPLOYED(
            Text.t("text.townsfolk.profession.unemployed.c8c80d"),
            null,
            Stat.VITALITY,
            Stat.LUCK,
            false),
    CHILD(
            Text.t("text.townsfolk.profession.child.6842c7"),
            BuildingType.SCHOOL,
            Stat.INTELLIGENCE,
            Stat.AGILITY,
            false),
    MAYOR(
            Text.t("text.townsfolk.profession.mayor.96ea89"),
            BuildingType.TOWN_HALL,
            Stat.CHARISMA,
            Stat.INTELLIGENCE,
            false),
    TRADER(
            Text.t("text.townsfolk.profession.trader.de5e04"),
            BuildingType.TOWN_HALL,
            Stat.CHARISMA,
            Stat.LUCK,
            false),
    VISITOR(
            Text.t("text.townsfolk.profession.visitor.c909c1"),
            null,
            Stat.CHARISMA,
            Stat.LUCK,
            false),
    MERCHANT(
            Text.t("text.townsfolk.profession.wandering_merchant.c36e67"),
            null,
            Stat.CHARISMA,
            Stat.LUCK,
            false),
    FARMER(
            Text.t("text.townsfolk.profession.farmer.e5c4e4"),
            BuildingType.FARM,
            Stat.STRENGTH,
            Stat.VITALITY,
            true),
    LUMBERJACK(
            Text.t("text.townsfolk.profession.lumberjack.32ed08"),
            BuildingType.LUMBERYARD,
            Stat.STRENGTH,
            Stat.AGILITY,
            true),
    BUTCHER(
            Text.t("text.townsfolk.profession.butcher.bad034"),
            BuildingType.BUTCHERY,
            Stat.STRENGTH,
            Stat.AGILITY,
            true),
    MINER(
            Text.t("text.townsfolk.profession.miner.448600"),
            BuildingType.MINE,
            Stat.STRENGTH,
            Stat.LUCK,
            true),
    TAVERN_KEEPER(
            Text.t("text.townsfolk.profession.tavern_keeper.b3fa5a"),
            BuildingType.TAVERN,
            Stat.CHARISMA,
            Stat.INTELLIGENCE,
            true),
    BARD(
            Text.t("text.townsfolk.profession.bard.fa4fe5"),
            BuildingType.TAVERN,
            Stat.CHARISMA,
            Stat.AGILITY,
            true),
    GUARD(
            Text.t("text.townsfolk.profession.guard.6e6656"),
            BuildingType.BARRACKS,
            Stat.STRENGTH,
            Stat.VITALITY,
            true),
    CHEF(
            Text.t("text.townsfolk.profession.chef.46de84"),
            BuildingType.KITCHEN,
            Stat.INTELLIGENCE,
            Stat.AGILITY,
            true),
    FISHERMAN(
            Text.t("text.townsfolk.profession.fisherman.cc3995"),
            BuildingType.DOCK,
            Stat.LUCK,
            Stat.VITALITY,
            true),
    TEACHER(
            Text.t("text.townsfolk.profession.teacher.da33dd"),
            BuildingType.SCHOOL,
            Stat.INTELLIGENCE,
            Stat.CHARISMA,
            true),
    BLACKSMITH(
            Text.t("text.townsfolk.profession.blacksmith.191a40"),
            BuildingType.FORGE,
            Stat.STRENGTH,
            Stat.INTELLIGENCE,
            true),
    SHEPHERD(
            Text.t("text.townsfolk.profession.shepherd.8336aa"),
            BuildingType.SHEEPFOLD,
            Stat.AGILITY,
            Stat.CHARISMA,
            true),
    SCHOLAR(
            Text.t("text.townsfolk.profession.scholar.3c4797"),
            BuildingType.LIBRARY,
            Stat.INTELLIGENCE,
            Stat.LUCK,
            true),
    PRIEST(
            Text.t("text.townsfolk.profession.priest.b45c52"),
            BuildingType.CHURCH,
            Stat.CHARISMA,
            Stat.INTELLIGENCE,
            true),
    ENCHANTER(
            Text.t("text.townsfolk.profession.enchanter.c47bb7"),
            BuildingType.LIBRARY,
            Stat.INTELLIGENCE,
            Stat.LUCK,
            true),
    TAMER(
            Text.t("text.townsfolk.profession.tamer.bea3fa"),
            BuildingType.PET_PASTURE,
            Stat.CHARISMA,
            Stat.AGILITY,
            true),
    ARTIST(
            Text.t("text.townsfolk.profession.artist.6c3f3d"),
            BuildingType.WORKSHOP,
            Stat.CHARISMA,
            Stat.INTELLIGENCE,
            true),
    EXPLORER(
            Text.t("text.townsfolk.profession.explorer.8b3ee4"),
            null,
            Stat.VITALITY,
            Stat.LUCK,
            true),
    NURSE(
            Text.t("text.townsfolk.profession.nurse"),
            BuildingType.HOSPITAL,
            Stat.INTELLIGENCE,
            Stat.VITALITY,
            true),
    HERBALIST(
            Text.t("text.townsfolk.profession.herbalist"),
            BuildingType.HERBALIST_HUT,
            Stat.INTELLIGENCE,
            Stat.LUCK,
            true),
    BEEKEEPER(
            Text.t("text.townsfolk.profession.beekeeper"),
            BuildingType.APIARY,
            Stat.AGILITY,
            Stat.VITALITY,
            true),
    TAILOR(
            Text.t("text.townsfolk.profession.tailor"),
            BuildingType.TAILOR_SHOP,
            Stat.AGILITY,
            Stat.INTELLIGENCE,
            true),
    MILLER(
            Text.t("text.townsfolk.profession.miller"),
            BuildingType.MILL,
            Stat.STRENGTH,
            Stat.VITALITY,
            true),
    JEWELER(
            Text.t("text.townsfolk.profession.jeweler"),
            BuildingType.JEWELRY_SHOP,
            Stat.CHARISMA,
            Stat.LUCK,
            true),
    SHOPKEEPER(
            Text.t("text.townsfolk.profession.shopkeeper"),
            BuildingType.GENERAL_STORE,
            Stat.CHARISMA,
            Stat.INTELLIGENCE,
            true),
    CARRIER(
            Text.t("text.townsfolk.profession.carrier"),
            BuildingType.STABLE,
            Stat.VITALITY,
            Stat.CHARISMA,
            true),
    BANKER(
            Text.t("text.townsfolk.profession.banker"),
            BuildingType.BANK,
            Stat.INTELLIGENCE,
            Stat.CHARISMA,
            true),
    JAILER(
            Text.t("text.townsfolk.profession.jailer"),
            BuildingType.JAIL,
            Stat.STRENGTH,
            Stat.AGILITY,
            true),
    WRITER(
            Text.t("text.townsfolk.profession.writer"),
            BuildingType.LIBRARY,
            Stat.INTELLIGENCE,
            Stat.CHARISMA,
            true),
    WINEMAKER(
            Text.t("text.townsfolk.profession.winemaker"),
            BuildingType.WINERY,
            Stat.VITALITY,
            Stat.INTELLIGENCE,
            true),
    DAIRYMAN(
            Text.t("text.townsfolk.profession.dairyman"),
            BuildingType.COWSHED,
            Stat.AGILITY,
            Stat.VITALITY,
            true),
    FIREFIGHTER(
            Text.t("text.townsfolk.profession.firefighter"),
            BuildingType.FIRE_STATION,
            Stat.STRENGTH,
            Stat.VITALITY,
            true),
    DANCER(
            Text.t("text.townsfolk.profession.dancer"),
            BuildingType.TAVERN,
            Stat.CHARISMA,
            Stat.AGILITY,
            true),
    NANNY(
            Text.t("text.townsfolk.profession.nanny"),
            BuildingType.SCHOOL,
            Stat.CHARISMA,
            Stat.VITALITY,
            true),
    HUNTER(
            Text.t("text.townsfolk.profession.hunter"),
            BuildingType.HUNTER_HUT,
            Stat.AGILITY,
            Stat.LUCK,
            true),
    POULTRY_KEEPER(
            Text.t("village.profession.poultry_keeper"),
            BuildingType.CHICKEN_COOP,
            Stat.AGILITY,
            Stat.VITALITY,
            true),
    TOOLMAKER(
            Text.t("village.profession.toolmaker"),
            BuildingType.TOOL_WORKSHOP,
            Stat.AGILITY,
            Stat.INTELLIGENCE,
            true),
    ARMORER(
            Text.t("village.profession.armorer"),
            BuildingType.ARMORER_SHOP,
            Stat.STRENGTH,
            Stat.AGILITY,
            true),
    BREWER(
            Text.t("village.profession.brewer"),
            BuildingType.BREWERY,
            Stat.VITALITY,
            Stat.INTELLIGENCE,
            true),
    GARDENER(
            Text.t("village.profession.gardener"),
            BuildingType.FLOWER_GARDEN,
            Stat.AGILITY,
            Stat.INTELLIGENCE,
            true),
    APOTHECARY(
            Text.t("text.townsfolk.profession.apothecary"),
            BuildingType.HOSPITAL,
            Stat.INTELLIGENCE,
            Stat.AGILITY,
            true),
    GUARD_COOK(
            Text.t("village.profession.guard_cook"),
            BuildingType.GUARD_KITCHEN,
            Stat.INTELLIGENCE,
            Stat.VITALITY,
            true),
    BATH_ATTENDANT(
            Text.t("village.profession.bath_attendant"),
            BuildingType.BATHHOUSE,
            Stat.VITALITY,
            Stat.CHARISMA,
            true),
    CATTLE_KEEPER(
            Text.t("village.profession.cattle_keeper"),
            BuildingType.COWSHED,
            Stat.STRENGTH,
            Stat.VITALITY,
            true),
    SWINEHERD(
            Text.t("village.profession.swineherd"),
            BuildingType.PIGSTY,
            Stat.STRENGTH,
            Stat.AGILITY,
            true),
    RABBIT_KEEPER(
            Text.t("village.profession.rabbit_keeper"),
            BuildingType.RABBITRY,
            Stat.AGILITY,
            Stat.LUCK,
            true),
    GOATHERD(
            Text.t("village.profession.goatherd"),
            BuildingType.GOAT_PEN,
            Stat.AGILITY,
            Stat.VITALITY,
            true),
    GROOM(
            Text.t("village.profession.groom"),
            BuildingType.STABLE,
            Stat.AGILITY,
            Stat.CHARISMA,
            true),
    CHEESEMAKER(
            Text.t("village.profession.cheesemaker"),
            BuildingType.CHEESE_DAIRY,
            Stat.INTELLIGENCE,
            Stat.VITALITY,
            true),
    BAKER(
            Text.t("village.profession.baker"),
            BuildingType.BAKERY,
            Stat.INTELLIGENCE,
            Stat.AGILITY,
            true),
    VINE_GROWER(
            Text.t("village.profession.vine_grower"),
            BuildingType.VINEYARD,
            Stat.AGILITY,
            Stat.VITALITY,
            true),
    BOUNCER(
            Text.t("village.profession.bouncer"),
            BuildingType.TAVERN,
            Stat.CHARISMA,
            Stat.STRENGTH,
            true),
    JUDGE(
            Text.t("village.profession.judge"),
            BuildingType.COURT,
            Stat.INTELLIGENCE,
            Stat.CHARISMA,
            true),
    PENSIONER(Text.t("village.life.pensioner"), null, Stat.VITALITY, Stat.LUCK, false),
    COURIER(
            Text.t("village.profession.courier"),
            BuildingType.COURIER_YARD,
            Stat.AGILITY,
            Stat.VITALITY,
            true),
    CHURCH_ATTENDANT(
            Text.t("village.parish.attendant"),
            BuildingType.CHURCH,
            Stat.CHARISMA,
            Stat.VITALITY,
            true),
    GROUNDSKEEPER(
            Text.t("village.parish.keeper"),
            BuildingType.GRAVEYARD,
            Stat.VITALITY,
            Stat.STRENGTH,
            true),
    PHYSICIAN(
            Text.t("text.townsfolk.profession.physician"),
            BuildingType.HOSPITAL,
            Stat.INTELLIGENCE,
            Stat.VITALITY,
            true);

    private static final Map<String, Profession> BY_KEY;

    static {
        Map<String, Profession> roles = new HashMap<>();
        for (Profession role : values()) roles.put(role.key, role);
        roles.put("doctor", NURSE); // Original save format.
        BY_KEY = Map.copyOf(roles);
    }

    private final String key = name().toLowerCase(Locale.ROOT);
    public final Component displayName;
    public final @Nullable BuildingType workplace;
    public final Stat primary;
    public final Stat secondary;
    public final boolean assignable;

    public boolean worksAt(BuildingType type) {
        return type != null
                && (this.workplace == type
                        || this == COURIER && type == BuildingType.STABLE
                        || this.workplace == BuildingType.TAVERN && type.isVenue()
                        || this == DAIRYMAN && type == BuildingType.GOAT_PEN
                        || this == GARDENER && type == BuildingType.ORCHARD
                        || this == WINEMAKER && type == BuildingType.VINEYARD);
    }

    public boolean hasServiceSupplies() {
        return this != PENSIONER && this.ordinal() >= NURSE.ordinal();
    }

    public boolean keepsShop() {
        return switch (this) {
            case FARMER,
                    LUMBERJACK,
                    MINER,
                    FISHERMAN,
                    SHEPHERD,
                    POULTRY_KEEPER,
                    SCHOLAR,
                    ENCHANTER,
                    BUTCHER,
                    TAVERN_KEEPER,
                    CHEF,
                    BLACKSMITH,
                    ARTIST,
                    HERBALIST,
                    BEEKEEPER,
                    TAILOR,
                    MILLER,
                    BREWER,
                    GARDENER,
                    JEWELER,
                    SHOPKEEPER,
                    WRITER,
                    WINEMAKER,
                    DAIRYMAN,
                    HUNTER,
                    TOOLMAKER,
                    ARMORER,
                    CARRIER,
                    CATTLE_KEEPER,
                    SWINEHERD,
                    RABBIT_KEEPER,
                    GOATHERD,
                    CHEESEMAKER,
                    BAKER,
                    VINE_GROWER ->
                    true;
            default -> false;
        };
    }

    Profession(
            Component displayName,
            @Nullable BuildingType workplace,
            Stat primary,
            Stat secondary,
            boolean assignable) {
        this.displayName = displayName;
        this.workplace = workplace;
        this.primary = primary;
        this.secondary = secondary;
        this.assignable = assignable;
    }

    public String key() {
        return this.key;
    }

    public Component displayName(boolean enabled) {
        if (this == PENSIONER && enabled) return Text.t("village.life.pensioner_female");
        if (this == NURSE && enabled) return Text.t("text.townsfolk.profession.nurse_female");
        return this == PRIEST && enabled
                ? Text.t("text.townsfolk.profession.nun.becc97")
                : this.displayName;
    }

    public static Profession byKey(@Nullable String key) {
        return key == null ? UNEMPLOYED : BY_KEY.getOrDefault(key, UNEMPLOYED);
    }

    public boolean isResidentRole() {
        return this != VISITOR && this != MERCHANT;
    }

    public boolean isWorker() {
        return this.assignable;
    }
}
