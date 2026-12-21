package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.network.resident.ResidentRoutePayload;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.ResidentMenuData;
import com.eli.townsfolk.village.book.VillageDebugData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.HarvestReport;
import com.eli.townsfolk.village.farming.PenSettings;
import com.eli.townsfolk.village.hospitality.InnRooms;
import com.eli.townsfolk.village.justice.CityLaws;
import com.eli.townsfolk.village.work.VillageAgenda;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Dispatches book commands on the server. Resolve each target in the authorized village before
 * applying any requested changes.
 */
public record VillageActionPayload(
        UUID village, String action, UUID resident, long building, String name)
        implements CustomPacketPayload {
    public VillageActionPayload(UUID village, String action, UUID resident, long building) {
        this(village, action, resident, building, "");
    }

    public static final Type<VillageActionPayload> TYPE =
            new Type<>(Townsfolk.id("village_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VillageActionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (b, p) -> {
                        b.writeUUID(p.village);
                        b.writeUtf(p.action, 24);
                        b.writeUUID(p.resident);
                        b.writeLong(p.building);
                        if (p.action.equals("rename")) b.writeUtf(p.name, Building.NAME_LENGTH);
                        else if (p.action.equals("field")) b.writeUtf(p.name, 128);
                    },
                    b -> {
                        UUID village = b.readUUID();
                        String action = b.readUtf(24);
                        return new VillageActionPayload(
                                village,
                                action,
                                b.readUUID(),
                                b.readLong(),
                                action.equals("rename")
                                        ? b.readUtf(Building.NAME_LENGTH)
                                        : action.equals("field") ? b.readUtf(128) : "");
                    });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static VillageActionPayload nearbyRoute(UUID resident) {
        return new VillageActionPayload(new UUID(0, 0), "nearby_route", resident, 0);
    }

    private static void showRoute(
            ServerPlayer player, UUID id, com.eli.townsfolk.entity.TownsfolkEntity resident) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                player, ResidentRoutePayload.capture(id, resident));
    }

    public static void handle(VillageActionPayload p, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    if (!(context.player() instanceof ServerPlayer player)) return;
                    switch (p.action) {
                        case "profile", "homes", "set_home", "auto_home" -> {
                            ResidentMenuData.handle(player, p);
                            return;
                        }
                        case "debug" -> {
                            VillageDebugData.send(player, p.village, p.resident, p.building);
                            return;
                        }
                    }
                    if (p.action.equals("nearby_route")) {
                        if (player.serverLevel().getEntity(p.resident)
                                        instanceof com.eli.townsfolk.entity.TownsfolkEntity resident
                                && player.distanceToSqr(resident) <= 32 * 32) {
                            long now = player.serverLevel().getGameTime();
                            var data = player.getPersistentData();
                            if (data.contains("townsfolk_route_at")
                                    && now - data.getLong("townsfolk_route_at") < 5) return;
                            data.putLong("townsfolk_route_at", now);
                            showRoute(player, p.resident, resident);
                        } else showRoute(player, p.resident, null);
                        return;
                    }
                    if (!player.getMainHandItem().is(ModItems.VILLAGE_LEDGER.get())
                            && !player.getOffhandItem().is(ModItems.VILLAGE_LEDGER.get())) return;
                    Village v = VillageManager.get(player.serverLevel()).byId(p.village);
                    if (v == null) return;
                    if (v.territory.distanceSquared(player.blockPosition(), v.townHallFrame)
                            > 160.0 * 160) return;
                    if (p.action.equals("family_tree")) {
                        long tick = player.serverLevel().getGameTime();
                        var data = player.getPersistentData();
                        if (data.contains("townsfolk_tree_at")
                                && tick - data.getLong("townsfolk_tree_at") < 3) return;
                        data.putLong("townsfolk_tree_at", tick);
                        var branch =
                                v.historyFamily.branch(
                                        p.resident, Math.clamp(p.building, -1, Integer.MAX_VALUE));
                        VillageViewPayload.send(player, branch.toString(), false);
                        return;
                    }
                    if (p.action.equals("show_route")) {
                        // Moving from the map to a projection must not compete with book edits for
                        // the same cooldown.
                        var data = player.getPersistentData();
                        long tick = player.serverLevel().getGameTime();
                        if (data.contains("townsfolk_book_route")
                                && data.getLong("townsfolk_book_route") == tick) return;
                        data.putLong("townsfolk_book_route", tick);
                        var resident = player.serverLevel().getEntity(p.resident);
                        showRoute(
                                player,
                                p.resident,
                                resident instanceof com.eli.townsfolk.entity.TownsfolkEntity folk
                                                && folk.getVillage() == v
                                        ? folk
                                        : null);
                        return;
                    }
                    long now = player.serverLevel().getGameTime();
                    String timer = "townsfolk_view_action";
                    if (player.getPersistentData().contains(timer)
                            && now - player.getPersistentData().getLong(timer) < 5) return;
                    player.getPersistentData().putLong(timer, now);
                    if (p.action.equals("show_zone")) {
                        Building building = v.buildings.get(p.building);
                        if (building != null)
                            com.eli.townsfolk.item.SurveySession.pin(player, building);
                        return;
                    }
                    if (p.action.equals("grave_card")) {
                        v.parish.sendCard(player, p.resident, true);
                        return;
                    }
                    if (p.action.equals("grave_pin")) {
                        var spot = v.parish.graveOf(p.resident);
                        if (spot != null)
                            com.eli.townsfolk.item.SurveySession.pinGrave(player, spot);
                        return;
                    }
                    if (p.action.equals("remove_zone")) {
                        BuildingZones.removeByPlayer(player, v, p.building);
                    } else {
                        if (!v.isInside(player.blockPosition()) || !v.mayGovern(player)) return;
                        switch (p.action) {
                            case "watch_distribute" -> {
                                if (p.building != 0 && p.building != 1) return;
                                v.watch.distribute(p.building == 1);
                            }
                            case "watch_role",
                                    "watch_shift",
                                    "watch_wait",
                                    "watch_ride",
                                    "watch_train",
                                    "watch_focus",
                                    "watch_add",
                                    "watch_remove",
                                    "watch_clear" -> {
                                if (!v.watch.edit(
                                        player.serverLevel(), p.resident, p.action, p.building)) {
                                    player.displayClientMessage(
                                            net.minecraft.network.chat.Component.translatable(
                                                    "village.watch.invalid"),
                                            true);
                                    return;
                                }
                            }
                            case "law_preset" -> {
                                var choices = CityLaws.Preset.values();
                                if (p.building < 0
                                        || p.building >= choices.length
                                        || choices[(int) p.building] == CityLaws.Preset.CUSTOM)
                                    return;
                                v.justice.laws().apply(choices[(int) p.building]);
                            }
                            case "law_auto" -> {
                                if (p.building != 0 && p.building != 1) return;
                                v.justice.laws().automatic(p.building == 1);
                            }
                            case "law_rule" -> {
                                long crime = p.resident.getLeastSignificantBits();
                                var choices = CityLaws.Penalty.values();
                                if (crime <= 0
                                        || crime >= Crime.values().length
                                        || p.building < 0
                                        || p.building >= choices.length
                                        || !v.justice
                                                .laws()
                                                .change(
                                                        Crime.values()[(int) crime],
                                                        choices[(int) p.building])) return;
                            }
                            case "case_revise" -> {
                                if (!v.justice.revise(
                                        player.serverLevel(), p.resident, p.building)) {
                                    player.displayClientMessage(
                                            net.minecraft.network.chat.Component.translatable(
                                                    "village.law.expired"),
                                            true);
                                    return;
                                }
                            }
                            case "watch_route" -> {
                                if (!v.watch.routes.assign(
                                        player.serverLevel(), v, p.resident, p.building)) {
                                    player.displayClientMessage(
                                            net.minecraft.network.chat.Component.translatable(
                                                    "village.watch.invalid"),
                                            true);
                                    return;
                                }
                            }
                            case "guard_dogs", "city_golems", "golem_post", "watch_dog" -> {
                                if (!v.defense.configure(p.action, p.resident, p.building)) return;
                            }
                            case "assign", "auto" -> {
                                var r = v.roster.get(p.resident);
                                if (r == null) return;
                                var profession =
                                        com.eli.townsfolk.entity.Profession.byKey(r.profession);
                                if (profession.workplace == null) return;
                                Building b = v.buildings.get(p.building);
                                if (p.action.equals("assign")
                                        && (b == null
                                                || !profession.worksAt(b.type)
                                                || b.animalTypePending)) return;
                                if (p.action.equals("assign")
                                        && b.type == BuildingType.GENERAL_STORE
                                        && v.shopOwners.containsKey(b.framePos)
                                        && !p.resident.equals(v.shopOwners.get(b.framePos))) return;
                                if (profession == com.eli.townsfolk.entity.Profession.SHOPKEEPER) {
                                    v.shopOwners
                                            .entrySet()
                                            .removeIf(e -> e.getValue().equals(p.resident));
                                    if (p.action.equals("assign"))
                                        v.shopOwners.put(b.framePos, p.resident);
                                }
                                v.farms.assign(
                                        p.resident, p.action.equals("auto") ? null : p.building);
                                if (player.serverLevel().getEntity(p.resident)
                                        instanceof com.eli.townsfolk.entity.TownsfolkEntity folk)
                                    folk.refreshWorkAssignment();
                            }
                            case "rename" -> {
                                Building target = v.buildings.get(p.building);
                                if (target == null) return;
                                target.rename(p.name);
                            }
                            case "rebuild" -> {
                                v.territory.rebuild(v.buildings.values());
                                v.invalidateCaches();
                            }
                            case "toggle_survey" -> v.discoverByEmblems = !v.discoverByEmblems;
                            case "library_start", "library_end", "library_children" -> {
                                Building library = v.buildings.get(p.building);
                                if (library == null
                                        || library.type != BuildingType.LIBRARY
                                        || p.resident.getMostSignificantBits()
                                                != library.type.ordinal()
                                        || !library.library.configure(
                                                p.action, p.resident.getLeastSignificantBits()))
                                    return;
                            }
                            case "field" -> {
                                if (!HarvestReport.configure(
                                        player.serverLevel(),
                                        v.buildings.get(p.building),
                                        p.resident.getMostSignificantBits(),
                                        p.resident.getLeastSignificantBits(),
                                        p.name)) return;
                            }
                            case "civic_policy" -> {
                                if (!v.economy.policy.configure(
                                        p.resident.getLeastSignificantBits(), p.building)) return;
                            }
                            case "room_preset", "room_grade", "room_guests", "room_municipal" -> {
                                if (!InnRooms.edit(
                                        v,
                                        v.buildings.get(p.building),
                                        p.action,
                                        p.resident.getMostSignificantBits(),
                                        p.resident.getLeastSignificantBits())) return;
                            }
                            case "venue_room_dorm",
                                    "venue_room_simple",
                                    "venue_room_comfort",
                                    "venue_room_luxury",
                                    "venue_room_family",
                                    "venue_markup",
                                    "venue_capacity",
                                    "venue_events",
                                    "venue_lodging",
                                    "venue_alcohol",
                                    "venue_autoHire" -> {
                                Building venue = v.buildings.get(p.building);
                                if (venue == null
                                        || !venue.type.isVenue()
                                        || p.resident.getMostSignificantBits()
                                                != venue.type.ordinal()
                                        || !venue.venuePolicy.configure(
                                                p.action.substring(6),
                                                p.resident.getLeastSignificantBits())) return;
                                Events.invalidate(v);
                            }
                            case "clinic_settings" -> {
                                Building hospital = v.buildings.get(p.building);
                                if (hospital == null
                                        || hospital.type
                                                != com.eli.townsfolk.village.building.BuildingType
                                                        .HOSPITAL
                                        || !hospital.clinic.configure(
                                                p.resident.getMostSignificantBits(),
                                                p.resident.getLeastSignificantBits())) return;
                            }
                            case "bank_limit", "bank_term", "bank_fee" -> {
                                if (p.resident.getMostSignificantBits()
                                                != BuildingType.BANK.ordinal()
                                        || !v.bankAccounts.configure(
                                                p.building,
                                                p.action,
                                                p.resident.getLeastSignificantBits())) return;
                            }
                            case "courier_range" -> {
                                Building base = v.buildings.get(p.building);
                                if (base == null
                                        || !com.eli.townsfolk.entity.Profession.COURIER.worksAt(
                                                base.type)
                                        || p.resident.getMostSignificantBits()
                                                != base.type.ordinal()
                                        || !v.deliveries.setRange(
                                                p.resident.getLeastSignificantBits())) return;
                            }
                            case "grave_style", "grave_unlock" -> {
                                boolean done =
                                        p.action.equals("grave_unlock")
                                                ? v.parish.unlockStyle(
                                                        player.serverLevel(), p.resident)
                                                : v.parish.restyle(
                                                        player.serverLevel(),
                                                        p.resident,
                                                        p.building);
                                if (!done) return;
                                v.parish.sendCard(player, p.resident, true);
                            }
                            case "grave_move" -> {
                                boolean done =
                                        v.parish.relocate(
                                                player.serverLevel(),
                                                v.buildings.get(p.building),
                                                p.resident);
                                player.displayClientMessage(
                                        net.minecraft.network.chat.Component.translatable(
                                                done
                                                        ? "village.parish.moved"
                                                        : "village.parish.blocked"),
                                        true);
                                v.parish.sendCard(player, p.resident, true);
                                if (!done) return;
                            }
                            case "grave_preview", "grave_apply", "grave_refresh" -> {
                                v.parish.edit(
                                        player, v.buildings.get(p.building), p.action, p.resident);
                                if (p.action.equals("grave_preview")) return;
                            }
                            case "pen_settings" -> {
                                if (!PenSettings.configure(
                                        player.serverLevel(),
                                        v,
                                        v.buildings.get(p.building),
                                        p.resident)) return;
                            }
                            case "pen_type" -> {
                                long type = p.resident.getLeastSignificantBits();
                                if (type < 0
                                        || type >= BuildingType.values().length
                                        || !PenSettings.convert(
                                                player.serverLevel(),
                                                v,
                                                v.buildings.get(p.building),
                                                BuildingType.values()[(int) type])) return;
                            }
                            case "hiring_toggle" -> v.hiring.toggle();
                            case "hiring_config" -> {
                                int role = (int) (p.resident.getLeastSignificantBits() >>> 32);
                                int target = (int) (p.resident.getLeastSignificantBits() & 65535);
                                int priority =
                                        (int)
                                                ((p.resident.getLeastSignificantBits() >>> 16)
                                                        & 65535);
                                var roles = com.eli.townsfolk.entity.Profession.values();
                                Building building = v.buildings.get(p.building);
                                if (building == null
                                        || role < 0
                                        || role >= roles.length
                                        || !v.hiring.configure(
                                                building, roles[role], target, priority)) return;
                            }
                            case "agenda_hours" -> {
                                int slot = (int) (p.building >>> 32);
                                if (slot < 0 || slot >= VillageAgenda.Slot.values().length) return;
                                var hours =
                                        new VillageAgenda.Window(
                                                (int) (p.building >>> 16) & 65535,
                                                (int) p.building & 65535);
                                if (!hours.valid() || hours.end() > 22000) return;
                                v.agendaHours.put(VillageAgenda.Slot.values()[slot], hours);
                                Events.invalidate(v);
                            }
                            case "release" -> {
                                if (v.roster.containsKey(p.resident) || v.onExpedition(p.resident))
                                    return;
                                v.releaseBed(p.resident);
                            }
                            default -> {
                                return;
                            }
                        }
                        VillageSavedData.get(player.serverLevel()).setDirty();
                    }
                    com.eli.townsfolk.server.BookSync.sendNow(player, v, false);
                });
    }
}
