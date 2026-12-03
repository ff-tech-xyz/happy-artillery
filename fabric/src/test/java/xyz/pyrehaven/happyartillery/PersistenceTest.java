package xyz.pyrehaven.happyartillery;

import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.impl.attachment.AttachmentRegistryImpl;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PersistenceTest {
    private static DynamicOps<Tag> registryOps;

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        HolderLookup.Provider registries = VanillaRegistries.createWorldLookup();
        registryOps = RegistryOps.create(NbtOps.INSTANCE, registries);
    }

    @Test
    void fabricRegistersTheExactReleasedPersistentAttachmentTypesOnce() throws ReflectiveOperationException {
        registerFabricSavedState();
        AttachmentType<?> ghastType = AttachmentRegistryImpl.get(
                Identifier.fromNamespaceAndPath("happy-artillery", "ghast_state"));
        AttachmentType<?> riderType = AttachmentRegistryImpl.get(
                Identifier.fromNamespaceAndPath("happy-artillery", "rider_state"));
        registerFabricSavedState();
        assertSame(ghastType, AttachmentRegistryImpl.get(ghastType.identifier()));
        assertSame(riderType, AttachmentRegistryImpl.get(riderType.identifier()));
        assertNotSame(ghastType, riderType);
        assertTrue(ghastType.isPersistent());
        assertTrue(riderType.isPersistent());
    }

    @Test
    void savedFieldsAreIdenticalForBothLoaders() {
        GhastState ghast = new GhastState(12.5, 4L, 5L, 6L, 7L, OptionalLong.of(9L),
                Optional.of(UUID.fromString("e514734c-ad6e-4538-b005-c6fc67b0547e")));
        assertEquals(GhastState.CODEC.encodeStart(NbtOps.INSTANCE, ghast).getOrThrow(),
                GhastState.MAP_CODEC.codec().encodeStart(NbtOps.INSTANCE, ghast).getOrThrow());
        RiderState rider = new RiderState(Optional.empty(), 3L, Optional.empty());
        assertEquals(RiderState.CODEC.encodeStart(NbtOps.INSTANCE, rider).getOrThrow(),
                RiderState.MAP_CODEC.codec().encodeStart(NbtOps.INSTANCE, rider).getOrThrow());
    }

    private static void registerFabricSavedState() throws ReflectiveOperationException {
        Class<?> store = Class.forName("xyz.pyrehaven.happyartillery.fabric.FabricSavedState");
        java.lang.reflect.Method register = store.getDeclaredMethod("register");
        register.setAccessible(true);
        register.invoke(store.getEnumConstants()[0]);
    }

    @Test
    void riderStateContainsOnlyRideTickAndHudCache() {
        assertEquals(List.of("riddenGhastId", "lastHandledTick", "hudCache"),
                Arrays.stream(RiderState.class.getRecordComponents())
                        .map(java.lang.reflect.RecordComponent::getName).toList());
    }

    @Test
    void riderStateRoundTripsOnlyRideTickAndHudCache() {
        UUID ride = UUID.fromString("8f3f0de4-d4a8-40f5-9a8d-9fcf04e99e22");
        RiderState state = new RiderState(Optional.of(ride), 48_121L,
                Optional.of(new RiderState.HudCache(0.875, "red", "NETHER · NO COOLING")));
        Tag encoded = RiderState.CODEC.encodeStart(registryOps, state).getOrThrow();
        RiderState decoded = RiderState.CODEC.parse(registryOps, encoded).getOrThrow();
        assertEquals(state, decoded);
        assertEquals(ride, decoded.riddenGhastId().orElseThrow());
        assertEquals(48_121L, decoded.lastHandledTick());
        assertEquals(state.hudCache(), decoded.hudCache());
        assertEquals(RiderState.fresh(), new RiderState(
                Optional.empty(), Long.MIN_VALUE, Optional.empty()));
    }

    @Test
    void legacyUnusedHudTimestampIsIgnoredDuringDecode() {
        RiderState decoded = RiderState.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"last_handled_tick":12,"hud_cache":{"boss_progress":0.5,
                "boss_color":"BLUE","action_bar_text":"READY","last_action_bar_tick":11}}
                """)).getOrThrow();

        assertEquals(12L, decoded.lastHandledTick());
        assertEquals(Optional.of(new RiderState.HudCache(0.5, "BLUE", "READY")),
                decoded.hudCache());
    }

    @Test
    void oneDeadlineConversionRoundsUpAndSaturatesForEveryPersistedTimer() {
        assertEquals(105L, GhastState.deadlineAfterSeconds(100L, 0.25));
        assertEquals(101L, GhastState.deadlineAfterSeconds(100L, 0.001));
        assertEquals(Long.MAX_VALUE,
                GhastState.deadlineAfterSeconds(Long.MAX_VALUE - 1L, 1.0));
        assertEquals(Long.MAX_VALUE,
                GhastState.deadlineAfterSeconds(-100L, Double.MAX_VALUE));
    }

    @Test
    void riderStateRejectsNullValueFields() {
        assertThrows(NullPointerException.class, () -> new RiderState(null, 0L, Optional.empty()));
        assertThrows(NullPointerException.class, () -> new RiderState(Optional.empty(), 0L, null));
        assertThrows(NullPointerException.class,
                () -> new RiderState.HudCache(0.0, null, ""));
        assertThrows(NullPointerException.class,
                () -> new RiderState.HudCache(0.0, "white", null));
    }

    @Test
    void ghastStatePersistsEveryOverworldGameTimeValue() {
        UUID riderId = UUID.fromString("377b6687-dcea-41a8-b213-724860ce2d25");
        GhastState scheduled = new GhastState(37.5, 12_000L, 12_020L, 12_100L, 12_200L,
                OptionalLong.of(12_040L), Optional.of(riderId));
        Tag encoded = GhastState.CODEC.encodeStart(NbtOps.INSTANCE, scheduled).getOrThrow();
        assertEquals(scheduled, GhastState.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow());
    }

    @Test
    void pendingDeadlineAndDetonatingRiderIdentityAreOnePersistedState() {
        UUID riderId = UUID.fromString("e514734c-ad6e-4538-b005-c6fc67b0547e");
        assertThrows(IllegalArgumentException.class,
                () -> new GhastState(1.0, 1L, 1L, 1L, 1L,
                        OptionalLong.of(2L), Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> new GhastState(1.0, 1L, 1L, 1L, 1L,
                        OptionalLong.empty(), Optional.of(riderId)));
    }

    @Test
    void stateReadsAndWritesGoThroughTheInstalledLoaderStore() {
        RecordingStore store = new RecordingStore();
        SavedState.install(store);
        RiderState initial = RiderState.fresh();
        RiderState updated = new RiderState(Optional.of(UUID.randomUUID()), 92L,
                Optional.of(new RiderState.HudCache(0.5, "yellow", "READY")));
        assertNull(RiderState.attached(null));
        RiderState.replace(null, initial);
        assertSame(initial, RiderState.attached(null));
        RiderState.replace(null, updated);
        assertSame(updated, RiderState.attached(null));
        GhastState ghast = GhastState.fresh();
        assertNull(GhastState.attached(null));
        GhastState.replace(null, ghast);
        assertSame(ghast, GhastState.attached(null));
    }

    private static final class RecordingStore implements SavedState.Store {
        private GhastState ghast;
        private RiderState rider;
        @Override public GhastState ghast(Entity entity) { return ghast; }
        @Override public void setGhast(Entity entity, GhastState state) { ghast = state; }
        @Override public RiderState rider(Entity entity) { return rider; }
        @Override public void setRider(Entity entity, RiderState state) { rider = state; }
    }
}
