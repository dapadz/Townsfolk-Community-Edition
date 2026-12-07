package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import net.minecraft.core.BlockPos;

/** Distinguishes residential beds from beds reserved for a building's service. */
public enum BedUse {
    HOME,
    WORKER,
    GUARD,
    GUEST,
    PATIENT,
    PRISONER,
    NONE;

    private static final java.util.Set<BuildingType> WORKPLACES =
            java.util.Arrays.stream(Profession.values())
                    .filter(p -> p.assignable && p.workplace != null)
                    .map(p -> p.workplace)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());

    public static BedUse of(BuildingType type) {
        return switch (type) {
            case HOUSE_SMALL, HOUSE_MEDIUM, HOUSE_LARGE, TOWN_HALL -> HOME;
            case BARRACKS -> GUARD;
            case TAVERN, INN -> GUEST;
            case HOSPITAL -> PATIENT;
            case COURT -> NONE;
            case JAIL -> PRISONER;
            default -> WORKPLACES.contains(type) ? WORKER : NONE;
        };
    }

    public boolean permitsHome(Profession profession) {
        if (profession == null) return this == HOME || this == GUARD || this == WORKER;
        return profession.isResidentRole()
                && (profession == Profession.GUARD
                        ? this == GUARD
                        : this == HOME || this == WORKER && profession.isWorker());
    }

    public static boolean owns(Village village, Building building, BlockPos bed) {
        var candidates = village.buildingsAt(bed);
        Building indexed =
                BuildingZones.mostSpecific(
                        candidates.stream()
                                .filter(
                                        candidate ->
                                                of(candidate.type) != NONE
                                                        && candidate.ownsPointsAt(bed)
                                                        && candidate.beds.contains(bed))
                                .toList(),
                        bed);
        Building room =
                BuildingZones.mostSpecific(
                        candidates.stream().filter(Building::manual).toList(), bed);
        return building.ownsPointsAt(bed)
                && (indexed == null
                        || indexed == building
                        || of(building.type) != WORKER && of(indexed.type) == of(building.type))
                && (room == null
                        || room == building
                        || of(building.type) != WORKER && of(room.type) == of(building.type));
    }
}
