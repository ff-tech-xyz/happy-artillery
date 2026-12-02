package xyz.pyrehaven.happyartillery.fabric;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import xyz.pyrehaven.happyartillery.GhastState;
import xyz.pyrehaven.happyartillery.RiderState;
import xyz.pyrehaven.happyartillery.SavedState;

/**
 * GhastState and RiderState saved as Fabric data attachments. The ids are the same as in 1.2,
 * so worlds saved with the Fabric-only builds load with their heat, cooldowns and rider state.
 */
enum FabricSavedState implements SavedState.Store {
    INSTANCE;

    private AttachmentType<GhastState> ghastType;
    private AttachmentType<RiderState> riderType;

    /** Called once at start-up, before any world loads. */
    synchronized void register() {
        if (ghastType == null) {
            ghastType = AttachmentRegistry.createPersistent(
                    Identifier.fromNamespaceAndPath("happy-artillery", "ghast_state"), GhastState.CODEC);
            riderType = AttachmentRegistry.createPersistent(
                    Identifier.fromNamespaceAndPath("happy-artillery", "rider_state"), RiderState.CODEC);
        }
    }

    @Override
    public GhastState ghast(Entity ghast) {
        return ((AttachmentTarget) ghast).getAttached(ghastType);
    }

    @Override
    public void setGhast(Entity ghast, GhastState state) {
        ((AttachmentTarget) ghast).setAttached(ghastType, state);
    }

    @Override
    public RiderState rider(Entity player) {
        return ((AttachmentTarget) player).getAttached(riderType);
    }

    @Override
    public void setRider(Entity player, RiderState state) {
        ((AttachmentTarget) player).setAttached(riderType, state);
    }
}
