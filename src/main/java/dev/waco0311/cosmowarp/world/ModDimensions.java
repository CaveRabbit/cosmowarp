package dev.waco0311.cosmowarp.world;

import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Hyperspace: an empty, zero-gravity void dimension where 1 block = HYPER_SCALE blocks of normal
 * space (Nether-style coordinate scaling, but 1:100). Entirely data-driven:
 *   data/cosmowarp/dimension_type/hyperspace.json    -- sky/light/height
 *   data/cosmowarp/dimension/hyperspace.json         -- void flat generator
 *   data/cosmowarp/worldgen/biome/hyperspace.json    -- fog/sky colours
 *   data/cosmowarp/dimension_physics/hyperspace.json -- Sable: zero gravity
 */
public final class ModDimensions {

    private ModDimensions() {}

    public static final double HYPER_SCALE = 100.0;

    public static final ResourceKey<Level> HYPERSPACE = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(Cosmonauticswarpdrive.MODID, "hyperspace"));

    /**
     * Deep Space Hyperspace: entered from Cosmonautics' Deep Space. Separate from HYPERSPACE
     * because the scale is completely different (Config.HYPER_DEEP_SCALE, default 1 : 100,000 --
     * interplanetary distances are ~10^9 blocks) and its X/Z mean "solar frame" coordinates, not
     * planet-surface coordinates. Same data files as hyperspace, *_deep.json.
     */
    public static final ResourceKey<Level> HYPERSPACE_DEEP = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(Cosmonauticswarpdrive.MODID, "hyperspace_deep"));

    public static boolean isHyperspace(ResourceKey<Level> dim) {
        return dim.equals(HYPERSPACE) || dim.equals(HYPERSPACE_DEEP);
    }

    /** Real blocks per hyperspace block in that dimension. */
    public static double scaleOf(ResourceKey<Level> dim) {
        return dim.equals(HYPERSPACE_DEEP) ? dev.waco0311.cosmowarp.Config.HYPER_DEEP_SCALE.get() : HYPER_SCALE;
    }
}
