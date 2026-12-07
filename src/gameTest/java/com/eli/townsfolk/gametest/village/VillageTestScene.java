package com.eli.townsfolk.gametest.village;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.fml.ModList;

/** A temporary town with a registered hall, configurable buildings and tracked residents. */
final class VillageTestScene {
    static final String ROOM = "service_test";

    private final GameTestHelper h;
    final ServerLevel level;
    final Village village;
    private final List<TownsfolkEntity> people = new ArrayList<>();
    private ServerPlayer surveyor;
    private EmbeddedChannel surveyChannel;

    /** Build the test floor at the start of the working day and register the town hall. */
    VillageTestScene(GameTestHelper h) {
        this.h = h;
        this.level = h.getLevel();
        this.level.setDayTime(2200);
        for (int x = 0; x <= 12; x++)
            for (int z = 0; z <= 12; z++)
                for (int y = 1; y <= 5; y++) {
                    h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
                }
        BlockPos hall = this.at(0, 2, 0);
        this.village = new Village(UUID.randomUUID(), "Systems test", hall);
        this.village.officialsSpawned = true;
        this.village.lastOfficialCheck = Integer.MAX_VALUE;
        this.village.lastSocialDay = Calendar.day(this.level);
        this.village.buildings.put(
                hall.asLong(),
                new Building(
                        BuildingType.TOWN_HALL,
                        hall,
                        hall,
                        Direction.WEST,
                        new BoundingBox(hall),
                        true));
        var result =
                BuildingZones.register(
                        this.level,
                        this.village,
                        BuildingType.TOWN_HALL,
                        hall.asLong(),
                        List.of(this.box(0, 1, 0, 1, 4, 1)),
                        List.of(this.entrance(0, 0)));
        h.assertTrue(result.building() != null, "Could not mark the existing town hall");
        VillageSavedData.get(this.level).villages.put(this.village.id, this.village);
    }

    ServerPlayer surveyPlayer() {
        return surveyPlayer(true);
    }

    /** Create an in-memory player with the permissions required by this scenario. */
    ServerPlayer surveyPlayer(boolean creative) {
        var server = level.getServer();
        var cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(UUID.randomUUID(), "test-mock-player"), false);
        surveyor =
                new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation()) {
                    @Override
                    public boolean isCreative() {
                        return creative;
                    }

                    @Override
                    public boolean isSpectator() {
                        return false;
                    }
                };
        var connection = new Connection(PacketFlow.SERVERBOUND);
        surveyChannel = new EmbeddedChannel(connection);
        if (creative && !ModList.get().isLoaded("foundation")) {
            server.getPlayerList().placeNewPlayer(connection, surveyor, cookie);
        } else {
            // Foundation sends recipes on login before a test client negotiates mod channels.
            // A listener alone is enough for its surveys and the survival permission checks.
            new ServerGamePacketListenerImpl(server, connection, surveyor, cookie);
        }
        return surveyor;
    }

    BlockPos at(int x, int y, int z) {
        return this.h.absolutePos(new BlockPos(x, y, z));
    }

    BoundingBox box(int x0, int y0, int z0, int x1, int y1, int z1) {
        return BoundingBox.fromCorners(this.at(x0, y0, z0), this.at(x1, y1, z1));
    }

    Building.Entrance entrance(int x, int z) {
        return new Building.Entrance(this.at(x, 2, z), Direction.WEST);
    }

    Building register(BuildingType type, List<BoundingBox> shape, Building.Entrance... entrances) {
        var result =
                BuildingZones.register(
                        this.level, this.village, type, null, shape, List.of(entrances));
        this.h.assertTrue(
                result.building() != null,
                "Could not register " + type + " (" + result.failure() + ")");
        return result.building();
    }

    void markHall() {
        var result =
                BuildingZones.register(
                        level,
                        village,
                        BuildingType.TOWN_HALL,
                        village.townHallFrame.asLong(),
                        List.of(box(0, 1, 0, 3, 4, 4)),
                        List.of(entrance(0, 2)));
        h.assertTrue(result.building() != null, "Could not enlarge the hall for hiring");
    }

    /** Spawn a registered resident with AI paused until the scenario explicitly enables it. */
    TownsfolkEntity folk(Profession profession, int x, int z) {
        TownsfolkEntity entity = ModEntities.TOWNSFOLK.get().create(this.level);
        BlockPos pos = this.at(x, 2, z);
        entity.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        entity.setProfession(profession);
        entity.setVillageId(this.village.id);
        entity.setNoAi(true);
        entity.setOnGround(true);
        this.level.addFreshEntity(entity);
        this.people.add(entity);
        this.village.residentsCache =
                this.people.stream()
                        .filter(resident -> resident.getProfession().isResidentRole())
                        .toList();
        this.village.noteResident(entity);
        return entity;
    }

    void walls() {
        for (int x = 6; x <= 12; x++)
            for (int z = 2; z <= 10; z++)
                for (int y = 2; y <= 5; y++) {
                    if (x == 6 || x == 12 || z == 2 || z == 10 || y == 5)
                        h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
        this.door(6, 4);
    }

    void door(int x, int z) {
        var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.WEST);
        this.h.setBlock(new BlockPos(x, 2, z), door);
        this.h.setBlock(
                new BlockPos(x, 3, z), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    BlockPos bed(int x, int z) {
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        this.h.setBlock(new BlockPos(x, 2, z + 1), bed.setValue(BedBlock.PART, BedPart.FOOT));
        this.h.setBlock(new BlockPos(x, 2, z), bed.setValue(BedBlock.PART, BedPart.HEAD));
        return this.at(x, 2, z);
    }

    Building clinic() {
        this.walls();
        this.bed(10, 6);
        this.h.setBlock(new BlockPos(8, 2, 5), Blocks.BREWING_STAND);
        this.h.setBlock(new BlockPos(9, 2, 7), Blocks.BARREL);
        return this.register(
                BuildingType.HOSPITAL, List.of(this.box(6, 1, 2, 12, 5, 10)), this.entrance(6, 4));
    }

    /** Release the mock connection, spawned residents and village saved data. */
    void cleanUp() {
        if (surveyor != null) surveyor.discard();
        if (surveyChannel != null) surveyChannel.finishAndReleaseAll();
        this.people.forEach(TownsfolkEntity::discard);
        VillageSavedData.get(this.level).villages.remove(this.village.id);
    }
}
