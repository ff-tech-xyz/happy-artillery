package xyz.pyrehaven.happyartillery;

import net.minecraft.world.entity.Entity;

import java.util.Objects;

/**
 * The one place GhastState and RiderState are read from and written to entities.
 *
 * Fabric and NeoForge each save data on entities their own way (data attachments), so the
 * running loader installs its storage here at start-up through {@link HappyArtillery.Registrar}.
 */
public final class SavedState {
    /** A loader's attachment storage. Reads return null when nothing has been saved yet. */
    public interface Store {
        GhastState ghast(Entity ghast);
        void setGhast(Entity ghast, GhastState state);
        RiderState rider(Entity player);
        void setRider(Entity player, RiderState state);
    }

    private static volatile Store store;

    private SavedState() {}

    public static void install(Store installed) {
        store = Objects.requireNonNull(installed, "store");
    }

    static Store store() {
        Store current = store;
        if (current == null) {
            throw new IllegalStateException("Happy Artillery saved state is not installed yet");
        }
        return current;
    }
}
