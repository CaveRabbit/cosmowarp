package dev.waco0311.cosmowarp.mixin;

import dev.devce.rocketnautics.api.orbit.DeepSpaceHelper;
import dev.devce.rocketnautics.client.render.HologramTableRenderer;
import dev.waco0311.cosmowarp.world.ModDimensions;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Lets Cosmonautics' Hologram Table work inside Deep Hyperspace.
 *
 * The renderer only uses the client's received DeepSpacePosition when the table is in Deep Space
 * (otherwise it looks for a planet linked to the dimension and gives up). While a player is in
 * Deep Hyperspace, HyperNavServer sends them a DeepSpacePosition for "where you'd be if you
 * dropped out now", so treating Deep Hyperspace as Deep Space here is all that is needed for the
 * table to show the ship moving between the planets.
 */
@Mixin(value = HologramTableRenderer.class, remap = false)
public abstract class HologramTableRendererMixin {

    @Redirect(
            method = "renderSafe(Ldev/devce/rocketnautics/content/blocks/HologramTableBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "INVOKE",
                    target = "Ldev/devce/rocketnautics/api/orbit/DeepSpaceHelper;isDeepSpace(Lnet/minecraft/world/level/Level;)Z"),
            remap = false)
    private boolean cosmowarp$deepHyperspaceCountsAsDeepSpace(Level level) {
        return DeepSpaceHelper.isDeepSpace(level)
                || (level != null && level.dimension().equals(ModDimensions.HYPERSPACE_DEEP));
    }
}
