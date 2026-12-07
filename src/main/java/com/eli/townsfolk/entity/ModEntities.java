package com.eli.townsfolk.entity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityType.Builder;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registers Townsfolk entity types and their default attributes. */
@EventBusSubscriber(modid = "townsfolk")
public class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, "townsfolk");
    public static final DeferredHolder<EntityType<?>, EntityType<TownsfolkEntity>> TOWNSFOLK =
            ENTITIES.register(
                    "townsfolk",
                    () ->
                            Builder.of(TownsfolkEntity::new, MobCategory.MISC)
                                    .sized(0.6F, 1.9F)
                                    .clientTrackingRange(10)
                                    .build("townsfolk"));
    public static final DeferredHolder<EntityType<?>, EntityType<SeatEntity>> SEAT =
            ENTITIES.register(
                    "seat",
                    () ->
                            Builder.of(SeatEntity::new, MobCategory.MISC)
                                    .sized(0.3F, 0.3F)
                                    .noSummon()
                                    .fireImmune()
                                    .clientTrackingRange(10)
                                    .updateInterval(20)
                                    .build("seat"));

    @SubscribeEvent
    public static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(TOWNSFOLK.get(), TownsfolkEntity.createAttributes().build());
    }
}
