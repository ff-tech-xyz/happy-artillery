package xyz.pyrehaven.happyartillery;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.entity.Entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/** Immutable persistent Happy Ghast state and deadline arithmetic in saved Overworld game-time ticks. */
public record GhastState(
        double heat,
        long heatAnchorTick,
        long firingWindowEndTick,
        long fireReadyTick,
        long cryReadyTick,
        OptionalLong detonateAtTick,
        Optional<UUID> detonatingRiderId) {
    private static final Codec<UUID> UUID_CODEC = Codec.STRING.xmap(UUID::fromString, UUID::toString);

    /** Saved fields; NeoForge attachments take this form directly. */
    public static final MapCodec<GhastState> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.DOUBLE.fieldOf("heat").forGetter(GhastState::heat),
            Codec.LONG.fieldOf("heat_anchor_tick").forGetter(GhastState::heatAnchorTick),
            Codec.LONG.fieldOf("firing_window_end_tick").forGetter(GhastState::firingWindowEndTick),
            Codec.LONG.fieldOf("fire_ready_tick").forGetter(GhastState::fireReadyTick),
            Codec.LONG.fieldOf("cry_ready_tick").forGetter(GhastState::cryReadyTick),
            Codec.LONG.optionalFieldOf("detonate_at_tick").forGetter(GhastState::boxedDetonateAtTick),
            UUID_CODEC.optionalFieldOf("detonating_rider_id").forGetter(GhastState::detonatingRiderId)
    ).apply(instance, GhastState::fromCodec));
    public static final Codec<GhastState> CODEC = MAP_CODEC.codec();

    public GhastState {
        Objects.requireNonNull(detonateAtTick, "detonateAtTick");
        Objects.requireNonNull(detonatingRiderId, "detonatingRiderId");
        if (detonateAtTick.isPresent() != detonatingRiderId.isPresent()) {
            throw new IllegalArgumentException(
                    "Pending detonation deadline and rider identity must be present together");
        }
    }

    public GhastState(
            double heat,
            long heatAnchorTick,
            long firingWindowEndTick,
            long fireReadyTick,
            long cryReadyTick,
            OptionalLong detonateAtTick) {
        this(heat, heatAnchorTick, firingWindowEndTick, fireReadyTick, cryReadyTick,
                detonateAtTick, Optional.empty());
    }

    public static GhastState fresh() {
        return new GhastState(
                0.0, 0L, 0L, 0L, 0L, OptionalLong.empty(), Optional.empty());
    }

    static long deadlineAfterSeconds(long now, double seconds) {
        double tickCount = seconds * 20.0;
        if (!Double.isFinite(tickCount)) {
            return Long.MAX_VALUE;
        }
        BigDecimal deadline = BigDecimal.valueOf(now).add(
                new BigDecimal(tickCount).setScale(0, RoundingMode.CEILING));
        return deadline.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0
                ? Long.MAX_VALUE
                : deadline.longValueExact();
    }

    /** The state saved on this entity, or null when none has been saved yet. */
    static GhastState attached(Entity entity) {
        return SavedState.store().ghast(entity);
    }

    static void replace(Entity entity, GhastState newState) {
        SavedState.store().setGhast(entity, newState);
    }

    private Optional<Long> boxedDetonateAtTick() {
        return detonateAtTick.isPresent()
                ? Optional.of(detonateAtTick.getAsLong())
                : Optional.empty();
    }

    private static GhastState fromCodec(
            double heat,
            long heatAnchorTick,
            long firingWindowEndTick,
            long fireReadyTick,
            long cryReadyTick,
            Optional<Long> detonateAtTick,
            Optional<UUID> detonatingRiderId) {
        return new GhastState(
                heat,
                heatAnchorTick,
                firingWindowEndTick,
                fireReadyTick,
                cryReadyTick,
                detonateAtTick.isPresent()
                        ? OptionalLong.of(detonateAtTick.orElseThrow())
                        : OptionalLong.empty(),
                detonatingRiderId);
    }
}
