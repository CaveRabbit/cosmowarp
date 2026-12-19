package dev.waco0311.cosmowarp.block;

import net.minecraft.util.StringRepresentable;

/** Visual state of the Hyper Drive block (blockstate "phase"); see HyperDriveBlockEntity#updateVisualState. */
public enum HyperDrivePhase implements StringRepresentable {
    IDLE("idle"),
    CHARGING("charging"),
    COOLDOWN("cooldown");

    private final String name;

    HyperDrivePhase(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
