package com.eli.townsfolk.client;

import com.eli.townsfolk.Townsfolk;
import net.minecraft.client.model.geom.ModelLayerLocation;

/** Defines the model layer identifiers used when baking resident geometry. */
public final class ModModelLayers {
    public static final ModelLayerLocation TOWNSFOLK =
            new ModelLayerLocation(Townsfolk.id("townsfolk"), "main");
    public static final ModelLayerLocation TOWNSFOLK_OUTFIT =
            new ModelLayerLocation(Townsfolk.id("townsfolk"), "outfit");
    public static final ModelLayerLocation TOWNSFOLK_ARMOUR_INNER =
            new ModelLayerLocation(Townsfolk.id("townsfolk"), "armour_inner");
    public static final ModelLayerLocation TOWNSFOLK_ARMOUR_OUTER =
            new ModelLayerLocation(Townsfolk.id("townsfolk"), "armour_outer");

    private ModModelLayers() {}
}
