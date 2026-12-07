package com.eli.townsfolk.item;

import com.eli.townsfolk.entity.ModEntities;
import net.minecraft.world.item.Item.Properties;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;

/** Creates residents using the Townsfolk spawning rules. */
public class TownsfolkSpawnEggItem extends DeferredSpawnEggItem {
    public TownsfolkSpawnEggItem(Properties properties) {
        super(ModEntities.TOWNSFOLK, 11570783, 4094526, properties);
    }
}
