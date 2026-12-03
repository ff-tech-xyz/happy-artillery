package xyz.pyrehaven.happyartillery;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.entity.Entity;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Immutable persistent rider identity, input deduplication, and HUD cache. */
public record RiderState(
        Optional<UUID> riddenGhastId,
        long lastHandledTick,
        Optional<HudCache> hudCache) {
    private static final Codec<UUID> UUID_CODEC = Codec.STRING.xmap(UUID::fromString, UUID::toString);

    /** Saved fields; NeoForge attachments take this form directly. */
    public static final MapCodec<RiderState> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            UUID_CODEC.optionalFieldOf("ridden_ghast_id").forGetter(RiderState::riddenGhastId),
            Codec.LONG.fieldOf("last_handled_tick").forGetter(RiderState::lastHandledTick),
            HudCache.CODEC.optionalFieldOf("hud_cache").forGetter(RiderState::hudCache)
    ).apply(instance, RiderState::new));
    public static final Codec<RiderState> CODEC = MAP_CODEC.codec();

    public RiderState {
        riddenGhastId = Objects.requireNonNull(riddenGhastId, "riddenGhastId");
        hudCache = Objects.requireNonNull(hudCache, "hudCache");
    }

    public static RiderState fresh() {
        return new RiderState(Optional.empty(), Long.MIN_VALUE, Optional.empty());
    }

    /** The state saved on this entity, or null when none has been saved yet. */
    static RiderState attached(Entity entity) {
        return SavedState.store().rider(entity);
    }

    static void replace(Entity entity, RiderState newState) {
        SavedState.store().setRider(entity, newState);
    }

    RiderState withRide(Optional<UUID> ride) {
        return new RiderState(ride, lastHandledTick, hudCache);
    }

    RiderState withLastHandledTick(long tick) {
        return new RiderState(riddenGhastId, tick, hudCache);
    }

    RiderState withHudCache(HudCache cache) {
        return new RiderState(riddenGhastId, lastHandledTick, Optional.of(cache));
    }

    public record HudCache(
            double bossProgress,
            String bossColor,
            String actionBarText) {
        public static final Codec<HudCache> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.DOUBLE.fieldOf("boss_progress").forGetter(HudCache::bossProgress),
                Codec.STRING.fieldOf("boss_color").forGetter(HudCache::bossColor),
                Codec.STRING.fieldOf("action_bar_text").forGetter(HudCache::actionBarText)
        ).apply(instance, HudCache::new));

        public HudCache {
            bossColor = Objects.requireNonNull(bossColor, "bossColor");
            actionBarText = Objects.requireNonNull(actionBarText, "actionBarText");
        }
    }
}
