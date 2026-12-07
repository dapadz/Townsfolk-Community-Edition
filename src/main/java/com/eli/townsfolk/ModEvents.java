package com.eli.townsfolk;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.HuntTownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageConverter;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.mission.Missions;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock;
import net.neoforged.neoforge.event.level.BlockEvent.BreakEvent;
import net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent.Detonate;
import net.neoforged.neoforge.event.level.LevelEvent.Unload;
import net.neoforged.neoforge.event.tick.LevelTickEvent.Post;

/** Bridges NeoForge game events to the village manager for the affected dimension. */
@EventBusSubscriber(modid = "townsfolk")
public class ModEvents {
    @SubscribeEvent
    public static void onEmblem(
            net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel() instanceof ServerLevel level
                && event.getTarget() instanceof ItemFrame frame
                && (event.getItemStack().getItem() instanceof com.eli.townsfolk.item.EmblemItem
                        || com.eli.townsfolk.village.building.BuildingScanner.emblemOf(frame)
                                != null))
            VillageManager.get(level)
                    .inspectEmblem(frame.blockPosition(), event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onSleep(net.neoforged.neoforge.event.level.SleepFinishedTimeEvent event) {
        if (event.getLevel() instanceof ServerLevel level
                && level == level.getServer().overworld()
                && event.getNewTime() > level.getDayTime())
            com.eli.townsfolk.village.VillageClock.get(level).sleep();
    }

    @SubscribeEvent
    public static void commands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        event.getDispatcher()
                .register(
                        net.minecraft.commands.Commands.literal("townsfolk")
                                .requires(s -> s.hasPermission(2))
                                .then(
                                        net.minecraft.commands.Commands.literal("calendar")
                                                .executes(
                                                        c -> {
                                                            c.getSource()
                                                                    .sendSuccess(
                                                                            () ->
                                                                                    com.eli
                                                                                            .townsfolk
                                                                                            .village
                                                                                            .Calendar
                                                                                            .describe(
                                                                                                    com
                                                                                                            .eli
                                                                                                            .townsfolk
                                                                                                            .village
                                                                                                            .Calendar
                                                                                                            .day(
                                                                                                                    c.getSource()
                                                                                                                            .getLevel())),
                                                                            false);
                                                            return 1;
                                                        })
                                                .then(
                                                        net.minecraft.commands.Commands.literal(
                                                                        "set")
                                                                .then(
                                                                        net.minecraft.commands
                                                                                .Commands.argument(
                                                                                        "day",
                                                                                        com.mojang
                                                                                                .brigadier
                                                                                                .arguments
                                                                                                .LongArgumentType
                                                                                                .longArg(
                                                                                                        1))
                                                                                .executes(
                                                                                        c -> {
                                                                                            com.eli
                                                                                                    .townsfolk
                                                                                                    .village
                                                                                                    .VillageClock
                                                                                                    .get(
                                                                                                            c.getSource()
                                                                                                                    .getLevel())
                                                                                                    .setDay(
                                                                                                            com
                                                                                                                            .mojang
                                                                                                                            .brigadier
                                                                                                                            .arguments
                                                                                                                            .LongArgumentType
                                                                                                                            .getLong(
                                                                                                                                    c,
                                                                                                                                    "day")
                                                                                                                    - 1);
                                                                                            return 1;
                                                                                        })))));
    }

    @SubscribeEvent
    public static void onLevelTick(Post levelTick) {
        if (levelTick.getLevel() instanceof ServerLevel level) {
            try {
                com.eli.townsfolk.village.VillageClock.tick(level);
                long started = System.nanoTime();
                try {
                    VillageManager.get(level).tick();
                } finally {
                    com.eli.townsfolk.server.TickMonitor.add(level, "villages", started);
                }
                VillageConverter.tick(level);
            } catch (Exception exception) {
                Townsfolk.LOGGER.error(
                        "Village tick failed in {}", level.dimension().location(), exception);
            }
        }
    }

    @SubscribeEvent
    public static void onBlockPlaced(EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            VillageManager.get(level).markChanged(event.getPos());
            if (event.getPlacedBlock().is(BlockTags.LOGS)) {
                BlockPos pos = event.getPos();

                try {
                    Village village = VillageManager.get(level).nearestVillage(pos, 96.0);
                    if (village == null) {
                        return;
                    }

                    village.noteBuiltLog(pos);
                    village.clearUnfinishedFell(pos);
                    VillageSavedData.get(level).setDirty();
                } catch (Exception exception) {
                    Townsfolk.LOGGER.error("Could not record a placed log at {}", pos, exception);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onBlockBroken(BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            VillageManager.get(level).markChanged(event.getPos());
            if (event.getState().is(BlockTags.LOGS)) {
                BlockPos pos = event.getPos();

                try {
                    Village village = VillageManager.get(level).nearestVillage(pos, 96.0);
                    if (village == null || !village.isBuiltLog(pos)) {
                        return;
                    }

                    village.clearBuiltLog(pos);
                    VillageSavedData.get(level).setDirty();
                } catch (Exception exception) {
                    Townsfolk.LOGGER.error("Could not forget a broken log at {}", pos, exception);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onExplode(Detonate explode) {
        if (explode.getLevel() instanceof ServerLevel level) {
            Entity directSourceEntity = explode.getExplosion().getDirectSourceEntity();
            if (directSourceEntity instanceof Creeper) {
                BlockPos position = BlockPos.containing(explode.getExplosion().center());
                if (VillageManager.get(level).villageAt(position) != null) {
                    explode.getAffectedBlocks().clear();
                    explode.getAffectedEntities()
                            .removeIf(
                                    entity ->
                                            entity instanceof TownsfolkEntity
                                                    || entity instanceof ItemFrame
                                                    || entity instanceof HangingEntity);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(Unload levelUnload) {
        if (levelUnload.getLevel() instanceof ServerLevel level) {
            VillageManager.clear(level);
            VillageConverter.clear(level);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level) {
            if (event.getEntity() instanceof TownsfolkEntity resident && resident.isSworn()) {
                try {
                    Village village = resident.getVillage();
                    if (village != null) {
                        village.noteReleased(resident.getUUID());
                        VillageSavedData.get(level).setDirty();
                    }
                } catch (Exception exception) {
                    Townsfolk.LOGGER.error(
                            "Failed to release a fallen guard from the retinue", exception);
                }
            }

            if (event.getEntity() instanceof Enemy) {
                if (event.getSource().getEntity() instanceof TownsfolkEntity currentResident) {
                    if (currentResident.isAlive() && !currentResident.isChild()) {
                        try {
                            currentResident.noteKill(event.getEntity().getMaxHealth());
                        } catch (Exception exception2) {
                            Townsfolk.LOGGER.error(
                                    "Failed to credit a kill to a townsperson", exception2);
                        }
                    }
                } else if (event.getSource().getEntity() instanceof ServerPlayer player) {
                    try {
                        Village town =
                                VillageManager.get(level)
                                        .nearestVillage(event.getEntity().blockPosition(), 96.0);
                        if (town == null) {
                            return;
                        }

                        for (TownsfolkEntity resident2 :
                                level.getEntitiesOfClass(
                                        TownsfolkEntity.class,
                                        event.getEntity().getBoundingBox().inflate(16.0),
                                        resident3 ->
                                                resident3.isAlive() && !resident3.isSleeping())) {
                            resident2.addRegard(
                                    player.getUUID(),
                                    resident2.getProfession() == Profession.GUARD ? 1 : 2);
                            if (resident2.getRandom().nextFloat() < 0.12F) {
                                resident2.remember(
                                        Text.t(
                                                "text.townsfolk.modevents.s_put_down_s_right_in_front_of_me.82ec02",
                                                player.getName().getString(),
                                                event.getEntity().getName()));
                            }
                        }

                        if (town.missions.isEmpty()) {
                            return;
                        }

                        Missions.noteKill(town, player.getUUID());
                        VillageSavedData.get(level).setDirty();
                    } catch (Exception exception3) {
                        Townsfolk.LOGGER.error(
                                "Failed to credit a kill to the notice board", exception3);
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public static void onChestOpened(RightClickBlock chestOpened) {
        if (chestOpened.getLevel() instanceof ServerLevel level) {
            Player entity = chestOpened.getEntity();
            if (!entity.isCreative()) {
                BlockPos pos = chestOpened.getPos();

                try {
                    Village village = VillageManager.get(level).villageAt(pos);
                    if (village == null || village.isOwner(entity.getUUID())) {
                        return;
                    }

                    if (HopperBlockEntity.getContainerAt(level, pos) == null) {
                        return;
                    }

                    long time = pos.asLong();
                    long timestamp = otherHalf(level, pos);
                    boolean enabled = false;

                    for (BlockPos position : village.treasuryContainers()) {
                        long time2 = position.asLong();
                        if (time2 == time || time2 == timestamp) {
                            enabled = true;
                            break;
                        }
                    }

                    boolean enabled2 = false;
                    if (!enabled && village.isOwned()) {
                        for (BlockPos pos2 : village.storageContainers()) {
                            long time3 = pos2.asLong();
                            if (time3 == time || time3 == timestamp) {
                                enabled2 = true;
                                break;
                            }
                        }
                    }

                    if (!enabled && !enabled2) {
                        return;
                    }

                    chestOpened.setCanceled(true);
                    var message =
                            village.isOwned()
                                    ? Text.t(
                                            "text.townsfolk.modevents.this_belongs_to_s_which_answers_to_s.580182",
                                            village.name,
                                            village.ownerName)
                                    : Text.t(
                                            "text.townsfolk.modevents.the_treasury_of_s_take_the_charter_from_th.ed711f",
                                            village.name);
                    entity.displayClientMessage(
                            Text.literal(message).withStyle(ChatFormatting.RED), true);
                } catch (Exception exception) {
                    Townsfolk.LOGGER.error("Failed to check who owns a village chest", exception);
                }
            }
        }
    }

    private static long otherHalf(ServerLevel level, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos);
        if (!(blockState.getBlock() instanceof ChestBlock)) {
            return pos.asLong();
        }

        if (!blockState.hasProperty(ChestBlock.TYPE)) {
            return pos.asLong();
        }

        ChestType value = blockState.getValue(ChestBlock.TYPE);
        return value == ChestType.SINGLE
                ? pos.asLong()
                : pos.relative(ChestBlock.getConnectedDirection(blockState)).asLong();
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level
                && event.getEntity() instanceof TownsfolkEntity folk) {
            var manager = VillageManager.get(level);
            var village = manager.byId(folk.getVillageId());
            if (village != null)
                com.eli.townsfolk.village.farming.PenSettings.updateKeeper(village, folk);
            manager.trackResident(folk);
        }
        if (event.getLevel() instanceof ServerLevel worldLevel) {
            if (event.getEntity() instanceof TownsfolkEntity folk && folk.getVillage() != null)
                folk.getVillage().noteResident(folk);
            if ((!(event.getEntity() instanceof Zombie)
                            || event.getEntity() instanceof ZombifiedPiglin)
                    && !(event.getEntity() instanceof AbstractSkeleton)
                    && !(event.getEntity() instanceof Raider)) {
                if (event.getEntity() instanceof Villager villager) {
                    if (VillageConverter.shouldConvert(villager)) {
                        try {
                            if (VillageConverter.convert(worldLevel, villager)) {
                                event.setCanceled(true);
                            }
                        } catch (Exception exception) {
                            Townsfolk.LOGGER.error("Failed to convert villager", exception);
                        }
                    }
                }
            } else {
                if (VillageManager.get(worldLevel)
                                .nearestVillage(event.getEntity().blockPosition(), 144.0)
                        != null) {
                    HuntTownsfolkGoal.attach((Mob) event.getEntity());
                }
            }
        }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onCustodyArrow(LivingIncomingDamageEvent event) {
        if (event.getSource().getDirectEntity()
                        instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow
                && arrow.getPersistentData().hasUUID("TownsfolkCustodyTarget")) {
            event.setCanceled(true);
            if (event.getEntity() instanceof TownsfolkEntity prisoner
                    && prisoner.isJailed()
                    && arrow.getPersistentData()
                            .getUUID("TownsfolkCustodyTarget")
                            .equals(prisoner.getUUID())
                    && (prisoner.services.escaping || prisoner.isUnderArrest())) {
                float health = prisoner.getHealth();
                prisoner.setHealth(Math.max(Math.min(health, 1.0F), health - 2.0F));
                prisoner.addEffect(
                        new net.minecraft.world.effect.MobEffectInstance(
                                net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 80, 2));
            }
            arrow.discard();
        }
    }

    @SubscribeEvent
    public static void onCaravanHurt(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof TownsfolkEntity resident) {
            if (resident.getCaravanId() != null && !resident.level().isClientSide) {
                if (event.getSource().getEntity() instanceof LivingEntity target) {
                    UUID caravanId = resident.getCaravanId();
                    if (!(target instanceof TownsfolkEntity currentResident
                            && caravanId.equals(currentResident.getCaravanId()))) {
                        for (TownsfolkEntity resident2 :
                                resident.level()
                                        .getEntitiesOfClass(
                                                TownsfolkEntity.class,
                                                resident.getBoundingBox().inflate(32.0),
                                                resident3 ->
                                                        resident3.isCaravanGuard()
                                                                && resident3.isAlive()
                                                                && caravanId.equals(
                                                                        resident3
                                                                                .getCaravanId()))) {
                            if (resident2 != target && resident2.getTarget() != target) {
                                resident2.setTarget(target);
                            }
                        }
                    }
                }
            }
        }
    }
}
