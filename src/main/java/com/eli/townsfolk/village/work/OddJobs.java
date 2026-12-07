package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * A single paid task per site and day. Its effect and payment are committed together on arrival.
 */
public final class OddJobs {
    public static final int PAY = 8;
    public static final double REACH = 2.8;

    private OddJobs() {}

    public record Task(
            Building site, BlockPos pos, String label, @Nullable TownsfolkEntity payer) {}

    public static boolean eligible(Profession p) {
        return switch (p) {
            case UNEMPLOYED, FARMER, GARDENER, MILLER, BAKER, FISHERMAN, BREWER -> true;
            default -> false;
        };
    }

    private static boolean nearby(TownsfolkEntity worker, Building site) {
        return worker.blockPosition()
                .closerThan(
                        site.doorPos, worker.getProfession() == Profession.UNEMPLOYED ? 64 : 24);
    }

    public static @Nullable Task find(ServerLevel level, TownsfolkEntity worker) {
        Village village = worker.getVillage();
        if (village == null || !eligible(worker.getProfession())) return null;
        return village.buildings.values().stream()
                .filter(
                        site ->
                                !site.helpedToday(level)
                                        && nearby(worker, site)
                                        && (site.type.isVenue()
                                                || site.type == BuildingType.KITCHEN
                                                || site.type == BuildingType.GRAVEYARD
                                                || site.type == BuildingType.TOWN_SQUARE))
                .sorted(
                        Comparator.comparingDouble(
                                site -> worker.distanceToSqr(site.doorPos.getCenter())))
                .filter(
                        site ->
                                village.farms.available(
                                        site.framePos, worker.getUUID(), level.getGameTime()))
                .map(site -> offer(level, village, site))
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private static @Nullable Task offer(ServerLevel level, Village village, Building site) {
        if (site.shopBusy
                || site.helpedToday(level)
                || !BuildingScanner.contentsLoaded(level, site)) return null;
        if (site.type == BuildingType.GRAVEYARD || site.type == BuildingType.TOWN_SQUARE) {
            BlockPos pos;
            String label;
            if (site.type == BuildingType.GRAVEYARD) {
                pos = village.parish.maintenance(level, site);
                label = "village.shift.graves";
            } else {
                long today = Calendar.day(level);
                boolean market = Market.active(village, today, level.getDayTime());
                if (market)
                    pos =
                            Market.stalls(village).stream()
                                    .filter(
                                            p ->
                                                    site.containsStall(p)
                                                            && LoadedChunks.contains(level, p)
                                                            && Market.stocked(level, p))
                                    .findFirst()
                                    .orElse(null);
                else if (Calendar.festivalOn(today) != null) pos = village.square(level);
                else return null;
                if (pos == null
                        || !site.contains(pos)
                        || village.residents().stream()
                                .noneMatch(
                                        f -> f.isAlive() && f.blockPosition().closerThan(pos, 8)))
                    return null;
                label = market ? "village.shift.market" : "village.shift.festival";
            }
            if (pos == null || village.economy.publicCash(level) < PAY) return null;
            return new Task(site, pos, label, null);
        }
        if (!site.enclosed || site.containers.isEmpty()) return null;
        if (site.type.isVenue()) {
            if (!site.tavern.needsTidying(level)) return null;
            var owner = site.tavern.owner(level, village, site);
            if (owner == null || site.tavern.available(owner) < PAY) return null;
            return new Task(
                    site,
                    site.workstations.isEmpty() ? site.insidePos() : site.workstations.getFirst(),
                    "village.shift.tables",
                    owner);
        }
        if (site.type != BuildingType.KITCHEN || site.workstations.isEmpty()) return null;
        var chef = Shops.keeper(village, site);
        if (chef == null
                || chef.getProfession() != Profession.CHEF
                || chef.spendable() < VillageEconomy.FOOD_RESERVE + PAY
                || village.economy.orders(level).containsKey(chef.getUUID())
                || Shops.count(level, site, VillageEconomy::meal)
                        >= AgriculturalDemand.mealTarget(level, village, site)) return null;
        return new Task(site, site.workstations.getFirst(), "village.shift.kitchen", chef);
    }

    public static boolean finish(ServerLevel level, TownsfolkEntity worker, Task job) {
        Village village = worker.getVillage();
        var site = job.site;
        if (village == null
                || !eligible(worker.getProfession())
                || worker == job.payer
                || !worker.isAlive()
                || village.buildings.get(site.framePos.asLong()) != site
                || !NavigationTargets.atInteraction(worker, job.pos, null, REACH)
                || !job.equals(offer(level, village, site))
                || !village.farms.available(site.framePos, worker.getUUID(), level.getGameTime()))
            return false;
        if (job.payer == null) {
            if (village.withdraw(level, PAY, BookAccounts.Flow.WAGES, false) != PAY) return false;
            if (site.type == BuildingType.GRAVEYARD) {
                if (!village.parish.tend(level, job.pos, worker, true)) {
                    village.earn(level, PAY);
                    return false;
                }
            } else
                for (var guest : village.residents())
                    if (guest != worker
                            && guest.isAlive()
                            && guest.blockPosition().closerThan(job.pos, 8)) guest.addHappiness(1);
        } else {
            if (site.type.isVenue()) {
                if (site.tavern.purchase(job.payer, PAY) != PAY) return false;
                site.tavern.tidied();
            } else job.payer.spend(PAY);
            village.economy.workingExpense(job.payer, PAY);
        }
        site.helpDay = Calendar.day(level);
        worker.earn(PAY);
        worker.remember(Text.t(job.label));
        VillageSavedData.get(level).setDirty();
        return true;
    }
}
