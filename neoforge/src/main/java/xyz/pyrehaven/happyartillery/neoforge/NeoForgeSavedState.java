package xyz.pyrehaven.happyartillery.neoforge;

import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import xyz.pyrehaven.happyartillery.GhastState;
import xyz.pyrehaven.happyartillery.RiderState;
import xyz.pyrehaven.happyartillery.SavedState;

/** GhastState and RiderState saved as NeoForge data attachments. */
enum NeoForgeSavedState implements SavedState.Store {
    INSTANCE;

    private static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, "happy_artillery");
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<GhastState>> GHAST =
            TYPES.register("ghast_state", () -> AttachmentType.builder(GhastState::fresh)
                    .serialize(GhastState.MAP_CODEC).build());
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<RiderState>> RIDER =
            TYPES.register("rider_state", () -> AttachmentType.builder(RiderState::fresh)
                    .serialize(RiderState.MAP_CODEC).build());

    static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }

    @Override
    public GhastState ghast(Entity ghast) {
        return ghast.getExistingDataOrNull(GHAST.get());
    }

    @Override
    public void setGhast(Entity ghast, GhastState state) {
        ghast.setData(GHAST.get(), state);
    }

    @Override
    public RiderState rider(Entity player) {
        return player.getExistingDataOrNull(RIDER.get());
    }

    @Override
    public void setRider(Entity player, RiderState state) {
        player.setData(RIDER.get(), state);
    }
}
