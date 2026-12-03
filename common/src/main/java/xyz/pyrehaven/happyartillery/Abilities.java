package xyz.pyrehaven.happyartillery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.happyghast.HappyGhast;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

/** Sole fire, cry, and detonation owner. */
public final class Abilities {
    private static final FuseQueue<ServerPlayer, HappyGhast> FUSES = new FuseQueue<>();
    private static final double LAUNCH_CLEARANCE = 0.01;
    // Vanilla HappyGhastModel harness squeeze; mouth texels sit 4.5 model pixels below face center.
    private static final double HARNESS_SQUEEZE = 15.0 / 16.0;
    private static final double MOUTH_FORWARD_OF_WIDTH = 0.5 * HARNESS_SQUEEZE;
    private static final double MOUTH_HEIGHT_OF_HEIGHT = 0.5 - (4.5 / 16.0) * HARNESS_SQUEEZE;
    private static final float MAX_AIM_YAW_FROM_FACE = 60.0F;

    private Abilities() {
    }

    static void onGhastLoad(HappyGhast ghast) {
        ServerPlayerDetonationAccess access = ServerPlayerDetonationAccess.INSTANCE;
        FUSES.onGhastLoad(ghast, access.attachedState(ghast), access);
    }

    static void onRiderAvailable(ServerPlayer rider) {
        FUSES.onRiderAvailable(Objects.requireNonNull(rider, "rider").getUUID());
    }

    static int runDueFuses(long now, MinecraftServer server) {
        return FUSES.runDue(now, Config.current(), new ServerPlayerDetonationAccess(server));
    }

    static void onServerStop() {
        FUSES.clear();
    }

    static FireOutcome fire(
            ServerPlayer pilot,
            HappyGhast ghast,
            GhastState state,
            long now,
            Config config,
            BiomeClass biomeClass) {
        return fire(pilot, ghast, state, now, config, biomeClass,
                ServerPlayerFireAccess.INSTANCE, FUSES, ServerPlayerDetonationAccess.INSTANCE);
    }

    static <P, G> FireOutcome fire(
            P pilot,
            G ghast,
            GhastState state,
            long now,
            Config config,
            BiomeClass biomeClass,
            FireAccess<P, G> access,
            FuseQueue<P, G> fuses,
            DetonationAccess<P, G> detonationAccess) {
        Objects.requireNonNull(pilot, "pilot");
        Objects.requireNonNull(ghast, "ghast");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(biomeClass, "biomeClass");
        Objects.requireNonNull(access, "access");
        if (!access.isPilot(pilot, ghast)) {
            return new Rejected(FireRejection.NOT_PILOT);
        }
        if (!config.fire().enabled()) {
            return new Rejected(FireRejection.DISABLED);
        }
        if (state.detonateAtTick().isPresent()) {
            return new Rejected(FireRejection.DETONATION_PENDING);
        }
        boolean inWater = access.inWater(ghast);
        if (inWater && config.water().blocksFiring()) {
            return new Rejected(FireRejection.IN_WATER);
        }
        if (now < state.fireReadyTick()) {
            return new Rejected(FireRejection.ON_COOLDOWN);
        }
        Heat.ShotResult shot = Heat.addShot(
                state, now, biomeClass.profile(config), config.heat());
        GhastState heated = shot.state();
        GhastState committed = new GhastState(
                heated.heat(),
                heated.heatAnchorTick(),
                heated.firingWindowEndTick(),
                GhastState.deadlineAfterSeconds(now, config.fire().shotCooldownSeconds()),
                heated.cryReadyTick(),
                heated.detonateAtTick(),
                heated.detonatingRiderId());
        if (shot.detonates()) {
            DetonationAccess<P, G> executionAccess = detonationAccess.executionAccess(ghast);
            long deadline = saturatedAdd(now, config.overheat().fuseTicks());
            GhastState pending = new GhastState(
                    committed.heat(), committed.heatAnchorTick(), committed.firingWindowEndTick(),
                    committed.fireReadyTick(), committed.cryReadyTick(),
                    java.util.OptionalLong.of(deadline),
                    java.util.Optional.of(executionAccess.riderId(pilot)));
            executionAccess.replaceState(ghast, pending);
            Optional<DetonationOutcome> immediate = fuses.submit(
                    ghast, pending, now, config, executionAccess);
            if (immediate.isPresent()) {
                DetonationOutcome detonation = immediate.orElseThrow();
                return detonation instanceof DetonationConsumed
                        ? new Detonated()
                        : new Rejected(FireRejection.EFFECT_FAILED);
            }
            return new DetonationPending(pending);
        }
        if (!access.addProjectile(pilot, ghast, config.fire().explosionPower())) {
            return new Rejected(FireRejection.EFFECT_FAILED);
        }
        access.replaceState(ghast, committed);
        return new Fired(committed);
    }

    static <P, G> DetonationOutcome executeDetonation(
            G ghast,
            long now,
            Config config,
            DetonationAccess<P, G> access) {
        Optional<GhastState> attached = access.attachedState(ghast);
        if (attached.isEmpty()) {
            return new DetonationIgnored();
        }
        GhastState current = attached.orElseThrow();
        if (current.detonateAtTick().isEmpty() || current.detonatingRiderId().isEmpty()) {
            return new DetonationIgnored();
        }
        return executeDetonation(ghast, current.detonateAtTick().getAsLong(),
                current.detonatingRiderId().orElseThrow(), now, config, access, attached);
    }

    private static <P, G> DetonationOutcome executeDetonation(
            G ghast,
            long expectedDeadline,
            UUID expectedRiderId,
            long now,
            Config config,
            DetonationAccess<P, G> access,
            Optional<GhastState> attached) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(access, "access");
        if (attached.isEmpty()) {
            return new DetonationIgnored();
        }
        GhastState current = attached.orElseThrow();
        if (current.detonateAtTick().isEmpty()
                || current.detonateAtTick().getAsLong() != expectedDeadline
                || current.detonatingRiderId().isEmpty()
                || !current.detonatingRiderId().orElseThrow().equals(expectedRiderId)
                || now < expectedDeadline) {
            return new DetonationIgnored();
        }
        P storedRider = access.resolveRider(ghast, expectedRiderId);
        if (storedRider == null) {
            return new DetonationDeferred(DetonationDeferral.RIDER_UNAVAILABLE);
        }
        Config.Overheat overheat = config.overheat();
        GhastState consumed = overheat.killsGhast()
                ? new GhastState(current.heat(), current.heatAnchorTick(),
                        current.firingWindowEndTick(), current.fireReadyTick(),
                        current.cryReadyTick(), java.util.OptionalLong.empty(),
                        java.util.Optional.empty())
                : new GhastState(0.0, now, now, now, current.cryReadyTick(),
                        java.util.OptionalLong.empty(), java.util.Optional.empty());
        access.replaceState(ghast, consumed);
        access.explode(storedRider, ghast, overheat.explosionPower(), overheat.breaksBlocks());
        int rejectedAttempts = 0;
        for (int index = 0; index < overheat.fireballCount(); index++) {
            if (!access.spawnFireball(ghast, sphereDirection(index, overheat.fireballCount()),
                    overheat.fireballSpeed(), overheat.fireballPower())) {
                rejectedAttempts++;
            }
        }
        if (overheat.breaksBlocks()) {
            int fireAttempts = overheat.firePlacementRadius() == 0.0
                    && overheat.firePlacementAttempts() > 0
                    ? 1 : overheat.firePlacementAttempts();
            for (int index = 0; index < fireAttempts; index++) {
                Vec3 offset = fireOffset(index, fireAttempts, overheat.firePlacementRadius());
                if (access.placeFire(ghast, offset) == FireAttempt.REJECTED) {
                    rejectedAttempts++;
                }
            }
        }
        if (overheat.killsGhast()) {
            access.remove(ghast);
        }
        return rejectedAttempts == 0
                ? new DetonationConsumed()
                : new DetonationConsumedWithFailures(rejectedAttempts);
    }


    private static Vec3 sphereDirection(int index, int count) {
        double y = 1.0 - 2.0 * (index + 0.5) / count;
        double radius = Math.sqrt(Math.max(0.0, 1.0 - y * y));
        double angle = index * Math.PI * (3.0 - Math.sqrt(5.0));
        return new Vec3(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
    }

    private static Vec3 fireOffset(int index, int count, double radius) {
        if (count == 0 || radius == 0.0) {
            return Vec3.ZERO;
        }
        double distance = radius * Math.sqrt((index + 0.5) / count);
        double angle = index * Math.PI * (3.0 - Math.sqrt(5.0));
        return new Vec3(Math.cos(angle) * distance, 0.0, Math.sin(angle) * distance);
    }

    static Vec3 mouth(AABB ghastBounds, float faceYawDegrees) {
        double yaw = Math.toRadians(faceYawDegrees);
        double forward = ghastBounds.getXsize() * MOUTH_FORWARD_OF_WIDTH;
        Vec3 center = ghastBounds.getCenter();
        return new Vec3(center.x - Math.sin(yaw) * forward,
                ghastBounds.minY + ghastBounds.getYsize() * MOUTH_HEIGHT_OF_HEIGHT,
                center.z + Math.cos(yaw) * forward);
    }

    static Vec3 clampAimToFace(Vec3 aim, float faceYawDegrees) {
        double horizontal = Math.sqrt(aim.x * aim.x + aim.z * aim.z);
        if (horizontal < 1.0E-6) {
            return aim; // Straight up/down has no meaningful yaw.
        }
        float aimYaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
        float offset = Mth.wrapDegrees(aimYaw - faceYawDegrees);
        if (Math.abs(offset) <= MAX_AIM_YAW_FROM_FACE) {
            return aim;
        }
        double yaw = Math.toRadians(faceYawDegrees + Math.copySign(MAX_AIM_YAW_FROM_FACE, offset));
        return new Vec3(-Math.sin(yaw) * horizontal, aim.y, Math.cos(yaw) * horizontal);
    }

    static Optional<Launch> launch(Vec3 start, Vec3 aim, AABB occupied, AABB projectileAtOrigin) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(aim, "aim");
        Objects.requireNonNull(occupied, "occupied");
        Objects.requireNonNull(projectileAtOrigin, "projectileAtOrigin");
        if (!finite(start) || !finite(aim) || !finite(occupied) || !finite(projectileAtOrigin)) {
            throw new IllegalArgumentException("fireball launch requires a finite non-zero aim");
        }
        if (aim.lengthSqr() <= 1.0E-12) {
            return Optional.empty();
        }
        Vec3 direction = aim.normalize();
        AABB expanded = occupied.inflate(
                projectileAtOrigin.getXsize() * 0.5 + LAUNCH_CLEARANCE,
                projectileAtOrigin.getYsize() * 0.5 + LAUNCH_CLEARANCE,
                projectileAtOrigin.getZsize() * 0.5 + LAUNCH_CLEARANCE);
        if (start.x < expanded.minX || start.x > expanded.maxX
                || start.y < expanded.minY || start.y > expanded.maxY
                || start.z < expanded.minZ || start.z > expanded.maxZ) {
            return Optional.empty();
        }
        double exit = Double.POSITIVE_INFINITY;
        exit = exitDistance(start.x, direction.x, expanded.minX, expanded.maxX, exit);
        exit = exitDistance(start.y, direction.y, expanded.minY, expanded.maxY, exit);
        exit = exitDistance(start.z, direction.z, expanded.minZ, expanded.maxZ, exit);
        if (!Double.isFinite(exit) || exit < 0.0) {
            return Optional.empty();
        }
        Vec3 center = start.add(direction.scale(exit));
        return Optional.of(new Launch(center.subtract(projectileAtOrigin.getCenter()), direction));
    }

    private static double exitDistance(
            double start, double direction, double minimum, double maximum, double current) {
        if (direction > 0.0) {
            return Math.min(current, (maximum - start) / direction);
        }
        if (direction < 0.0) {
            return Math.min(current, (minimum - start) / direction);
        }
        return current;
    }

    private static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    private static boolean finite(AABB bounds) {
        return Double.isFinite(bounds.minX) && Double.isFinite(bounds.minY)
                && Double.isFinite(bounds.minZ) && Double.isFinite(bounds.maxX)
                && Double.isFinite(bounds.maxY) && Double.isFinite(bounds.maxZ);
    }

    private static AABB occupiedBounds(HappyGhast ghast) {
        return ghast.getSelfAndPassengers()
                .map(Entity::getBoundingBox)
                .reduce(AABB::minmax)
                .orElseThrow();
    }

    record Launch(Vec3 origin, Vec3 direction) {
        Launch {
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(direction, "direction");
        }
    }

    static <P, G> CryOutcome cry(
            P pilot,
            G ghast,
            GhastState state,
            long now,
            Config config,
            CryAccess<P, G> access) {
        Objects.requireNonNull(pilot, "pilot");
        Objects.requireNonNull(ghast, "ghast");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(access, "access");
        if (!access.isPilot(pilot, ghast)) {
            return new CryRejected(CryRejection.NOT_PILOT);
        }
        if (!config.cry().enabled()) {
            return new CryRejected(CryRejection.DISABLED);
        }
        if (access.inWater(ghast)) {
            return new CryRejected(CryRejection.IN_WATER);
        }
        if (now < state.cryReadyTick()) {
            return new CryRejected(CryRejection.ON_COOLDOWN);
        }
        GhastState committed = new GhastState(
                state.heat(),
                state.heatAnchorTick(),
                state.firingWindowEndTick(),
                state.fireReadyTick(),
                GhastState.deadlineAfterSeconds(now, config.cry().cooldownSeconds()),
                state.detonateAtTick(),
                state.detonatingRiderId());
        access.playCry(ghast, config.cry().volume());
        access.replaceState(ghast, committed);
        return new Cried(committed);
    }



    private static long saturatedAdd(long value, long increment) {
        return increment > 0L && value > Long.MAX_VALUE - increment
                ? Long.MAX_VALUE
                : value + increment;
    }

    static final class FuseQueue<P, G> {
        private final PriorityQueue<FuseTask> tasks = new PriorityQueue<>(
                java.util.Comparator.comparingLong(FuseTask::deadline)
                        .thenComparingLong(FuseTask::sequence));
        private final Map<UUID, FuseTask> scheduled = new HashMap<>();
        private final Map<UUID, Set<FuseTask>> riderDeferred = new HashMap<>();
        private long nextSequence;

        void schedule(G ghast, GhastState state, DetonationAccess<P, G> access) {
            schedule(ghast, Optional.of(Objects.requireNonNull(state, "state")), access);
        }

        private void schedule(
                G ghast, Optional<GhastState> attached, DetonationAccess<P, G> access) {
            Objects.requireNonNull(access, "access");
            UUID ghastId = access.ghastId(ghast);
            FuseTask existing = scheduled.get(ghastId);
            if (attached.isEmpty() || attached.orElseThrow().detonateAtTick().isEmpty()
                    || attached.orElseThrow().detonatingRiderId().isEmpty()) {
                removeOwner(existing);
                return;
            }
            GhastState state = attached.orElseThrow();
            long deadline = state.detonateAtTick().getAsLong();
            UUID riderId = state.detonatingRiderId().orElseThrow();
            if (existing != null && existing.deadline() == deadline
                    && existing.riderId().equals(riderId)) {
                removeDeferred(existing);
                if (!tasks.contains(existing)) {
                    tasks.add(existing);
                }
                return;
            }
            removeOwner(existing);
            FuseTask task = new FuseTask(ghastId, deadline, riderId, nextSequence++);
            scheduled.put(ghastId, task);
            tasks.add(task);
        }

        Optional<DetonationOutcome> submit(
                G ghast,
                GhastState state,
                long now,
                Config config,
                DetonationAccess<P, G> access) {
            schedule(ghast, state, access);
            FuseTask task = scheduled.get(access.ghastId(ghast));
            if (task == null || task.deadline() > now) {
                return Optional.empty();
            }
            tasks.remove(task);
            return Optional.of(executeOwnedTask(task, now, config, access));
        }

        void onGhastLoad(
                G ghast, Optional<GhastState> state, DetonationAccess<P, G> access) {
            schedule(ghast, state, access);
        }

        int runDue(
                long now,
                Config config,
                DetonationAccess<P, G> access) {
            int detonations = 0;
            Throwable firstFailure = null;
            ArrayList<FuseTask> batch = new ArrayList<>();
            while (!tasks.isEmpty() && tasks.peek().deadline() <= now) {
                batch.add(tasks.remove());
            }
            for (FuseTask task : batch) {
                if (scheduled.get(task.ghastId()) != task) {
                    continue;
                }
                tasks.remove(task);
                try {
                    DetonationOutcome outcome = executeOwnedTask(task, now, config, access);
                    if (outcome instanceof DetonationConsumed
                            || outcome instanceof DetonationConsumedWithFailures) {
                        detonations++;
                    }
                } catch (RuntimeException | Error failure) {
                    if (firstFailure == null) {
                        firstFailure = failure;
                    } else if (firstFailure != failure) {
                        firstFailure.addSuppressed(failure);
                    }
                }
            }
            if (firstFailure instanceof Error error) {
                throw error;
            }
            if (firstFailure instanceof RuntimeException runtime) {
                throw runtime;
            }
            return detonations;
        }

        private DetonationOutcome executeOwnedTask(
                FuseTask task,
                long now,
                Config config,
                DetonationAccess<P, G> access) {
            try {
                G ghast = access.resolveGhast(task.ghastId());
                if (ghast == null) {
                    return new DetonationDeferred(DetonationDeferral.GHAST_UNLOADED);
                }
                return executeOwnedTask(task, ghast, now, config, access);
            } catch (RuntimeException | Error failure) {
                makeDormant(task);
                throw failure;
            }
        }

        private DetonationOutcome executeOwnedTask(
                FuseTask task,
                G ghast,
                long now,
                Config config,
                DetonationAccess<P, G> access) {
            DetonationOutcome outcome = executeDetonation(
                    ghast, task.deadline(), task.riderId(), now, config, access,
                    access.attachedState(ghast));
            if (outcome instanceof DetonationDeferred deferred
                    && deferred.reason() == DetonationDeferral.RIDER_UNAVAILABLE) {
                riderDeferred.computeIfAbsent(task.riderId(), ignored -> new LinkedHashSet<>())
                        .add(task);
            } else if (!(outcome instanceof DetonationDeferred)) {
                removeOwner(task);
            }
            return outcome;
        }

        int onRiderAvailable(UUID riderId) {
            Set<FuseTask> deferred = riderDeferred.remove(riderId);
            if (deferred == null) {
                return 0;
            }
            int reactivated = 0;
            for (FuseTask task : deferred) {
                if (scheduled.get(task.ghastId()) == task && !tasks.contains(task)) {
                    tasks.add(task);
                    reactivated++;
                }
            }
            return reactivated;
        }

        void clear() {
            tasks.clear();
            scheduled.clear();
            riderDeferred.clear();
        }

        private void removeOwner(FuseTask task) {
            if (task == null) {
                return;
            }
            tasks.remove(task);
            removeDeferred(task);
            scheduled.remove(task.ghastId(), task);
        }

        private void makeDormant(FuseTask task) {
            tasks.remove(task);
            removeDeferred(task);
        }

        private void removeDeferred(FuseTask task) {
            Set<FuseTask> deferred = riderDeferred.get(task.riderId());
            if (deferred == null) {
                return;
            }
            deferred.remove(task);
            if (deferred.isEmpty()) {
                riderDeferred.remove(task.riderId());
            }
        }
    }

    private record FuseTask(UUID ghastId, long deadline, UUID riderId, long sequence) {
        private FuseTask {
            Objects.requireNonNull(ghastId, "ghastId");
            Objects.requireNonNull(riderId, "riderId");
        }
    }

    sealed interface DetonationOutcome permits DetonationIgnored, DetonationDeferred,
            DetonationConsumed, DetonationConsumedWithFailures {
    }

    record DetonationIgnored() implements DetonationOutcome {
    }

    record DetonationDeferred(DetonationDeferral reason) implements DetonationOutcome {
        DetonationDeferred {
            Objects.requireNonNull(reason, "reason");
        }
    }

    record DetonationConsumed() implements DetonationOutcome {
    }

    record DetonationConsumedWithFailures(int rejectedAttempts) implements DetonationOutcome {
        DetonationConsumedWithFailures {
            if (rejectedAttempts < 1) {
                throw new IllegalArgumentException("rejectedAttempts must be positive");
            }
        }
    }

    enum DetonationDeferral {
        GHAST_UNLOADED,
        RIDER_UNAVAILABLE
    }

    enum FireAttempt {
        ACCEPTED,
        SKIPPED,
        REJECTED
    }

    sealed interface FireOutcome permits Fired, Detonated, DetonationPending, Rejected {
    }

    record Fired(GhastState state) implements FireOutcome {
        Fired {
            Objects.requireNonNull(state, "state");
        }
    }

    record DetonationPending(GhastState state) implements FireOutcome {
        DetonationPending {
            Objects.requireNonNull(state, "state");
        }
    }

    record Detonated() implements FireOutcome {
    }

    record Rejected(FireRejection reason) implements FireOutcome {
        Rejected {
            Objects.requireNonNull(reason, "reason");
        }
    }

    enum FireRejection {
        NOT_PILOT,
        DISABLED,
        DETONATION_PENDING,
        IN_WATER,
        ON_COOLDOWN,
        EFFECT_FAILED
    }

    sealed interface CryOutcome permits Cried, CryRejected {
    }

    record Cried(GhastState state) implements CryOutcome {
        Cried {
            Objects.requireNonNull(state, "state");
        }
    }

    record CryRejected(CryRejection reason) implements CryOutcome {
        CryRejected {
            Objects.requireNonNull(reason, "reason");
        }
    }

    enum CryRejection {
        NOT_PILOT,
        IN_WATER,
        DISABLED,
        ON_COOLDOWN
    }

    interface CryAccess<P, G> {
        boolean isPilot(P pilot, G ghast);

        boolean inWater(G ghast);

        void playCry(G ghast, double volume);

        void replaceState(G ghast, GhastState state);
    }

    interface FireAccess<P, G> {
        boolean isPilot(P pilot, G ghast);

        boolean inWater(G ghast);

        boolean addProjectile(P pilot, G ghast, int explosionPower);

        void replaceState(G ghast, GhastState state);
    }

    interface DetonationAccess<P, G> {
        default DetonationAccess<P, G> executionAccess(G ghast) {
            return this;
        }

        UUID riderId(P rider);

        UUID ghastId(G ghast);

        G resolveGhast(UUID ghastId);

        P resolveRider(G ghast, UUID riderId);

        Optional<GhastState> attachedState(G ghast);

        void replaceState(G ghast, GhastState state);

        void explode(P pilot, G ghast, double power, boolean breaksBlocks);

        boolean spawnFireball(G ghast, Vec3 direction, double speed, int power);

        FireAttempt placeFire(G ghast, Vec3 offset);

        void remove(G ghast);
    }


    enum ServerPlayerCryAccess implements CryAccess<ServerPlayer, HappyGhast> {
        INSTANCE;

        @Override
        public boolean isPilot(ServerPlayer pilot, HappyGhast ghast) {
            return Controls.ServerPlayerControlAccess.INSTANCE
                    .isControllingFirstPassenger(pilot, ghast);
        }

        @Override
        public boolean inWater(HappyGhast ghast) {
            return ghast.isInWater();
        }

        @Override
        public void playCry(HappyGhast ghast, double volume) {
            Level level = ghast.level();
            level.playSound(
                    null,
                    ghast.blockPosition(),
                    SoundEvents.GHAST_SCREAM,
                    SoundSource.HOSTILE,
                    (float) volume,
                    0.8F);
        }

        @Override
        public void replaceState(HappyGhast ghast, GhastState state) {
            GhastState.replace(ghast, state);
        }
    }

    /**
     * A vanilla fireball's spawn box. Looked up by id because the FIREBALL constant moved
     * from EntityType (26.1) to EntityTypes (26.2+).
     */
    static AABB fireballBounds() {
        return BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("fireball"))
                .getSpawnAABB(0.0, 0.0, 0.0);
    }

    enum ServerPlayerFireAccess implements FireAccess<ServerPlayer, HappyGhast> {
        INSTANCE;

        @Override
        public boolean isPilot(ServerPlayer pilot, HappyGhast ghast) {
            return Controls.ServerPlayerControlAccess.INSTANCE
                    .isControllingFirstPassenger(pilot, ghast);
        }

        @Override
        public boolean inWater(HappyGhast ghast) {
            return ghast.isInWater();
        }

        @Override
        public boolean addProjectile(ServerPlayer pilot, HappyGhast ghast, int explosionPower) {
            ServerLevel level = (ServerLevel) ghast.level();
            float faceYaw = ghast.getYRot();
            Optional<Launch> candidate = launch(
                    mouth(ghast.getBoundingBox(), faceYaw),
                    clampAimToFace(pilot.getViewVector(1.0F), faceYaw), occupiedBounds(ghast),
                    fireballBounds());
            if (candidate.isEmpty()) {
                return false;
            }
            Launch launch = candidate.get();
            LargeFireball projectile = new LargeFireball(
                    level, ghast, launch.direction(), explosionPower);
            projectile.setPos(launch.origin());
            if (!level.addFreshEntity(projectile)) {
                return false;
            }
            if (!ghast.isSilent()) {
                level.levelEvent(null, 1016, ghast.blockPosition(), 0);
            }
            return true;
        }

        @Override
        public void replaceState(HappyGhast ghast, GhastState state) {
            GhastState.replace(ghast, state);
        }
    }

    private static final class ServerPlayerDetonationAccess
            implements DetonationAccess<ServerPlayer, HappyGhast> {
        private static final ServerPlayerDetonationAccess INSTANCE =
                new ServerPlayerDetonationAccess(null);
        private final MinecraftServer server;

        private ServerPlayerDetonationAccess(MinecraftServer server) {
            this.server = server;
        }

        @Override
        public DetonationAccess<ServerPlayer, HappyGhast> executionAccess(HappyGhast ghast) {
            return new ServerPlayerDetonationAccess(ghast.level().getServer());
        }

        @Override
        public UUID riderId(ServerPlayer rider) {
            return rider.getUUID();
        }

        @Override
        public UUID ghastId(HappyGhast ghast) {
            return ghast.getUUID();
        }

        @Override
        public HappyGhast resolveGhast(UUID ghastId) {
            if (server == null) {
                throw new IllegalStateException("UUID resolution requires server context");
            }
            for (ServerLevel level : server.getAllLevels()) {
                Entity entity = level.getEntity(ghastId);
                if (entity instanceof HappyGhast ghast) {
                    return ghast;
                }
            }
            return null;
        }

        @Override
        public ServerPlayer resolveRider(HappyGhast ghast, UUID riderId) {
            ServerLevel level = (ServerLevel) ghast.level();
            return level.getServer().getPlayerList().getPlayer(riderId);
        }

        @Override
        public Optional<GhastState> attachedState(HappyGhast ghast) {
            return Optional.ofNullable(GhastState.attached(ghast));
        }

        @Override
        public void replaceState(HappyGhast ghast, GhastState state) {
            GhastState.replace(ghast, state);
        }
        @Override
        public void explode(
                ServerPlayer pilot, HappyGhast ghast, double power, boolean breaksBlocks) {
            Level level = ghast.level();
            level.explode(pilot, ghast.getX(), ghast.getY(), ghast.getZ(), (float) power,
                    breaksBlocks ? Level.ExplosionInteraction.MOB : Level.ExplosionInteraction.NONE);
        }

        @Override
        public boolean spawnFireball(HappyGhast ghast, Vec3 direction, double speed, int power) {
            ServerLevel level = (ServerLevel) ghast.level();
            Optional<Launch> candidate = launch(
                    ghast.getBoundingBox().getCenter(), direction, occupiedBounds(ghast),
                    fireballBounds());
            if (candidate.isEmpty()) {
                return false;
            }
            Launch launch = candidate.get();
            LargeFireball fireball = new LargeFireball(level, ghast, launch.direction(), power);
            fireball.setPos(launch.origin());
            fireball.setDeltaMovement(launch.direction().scale(speed));
            return level.addFreshEntity(fireball);
        }

        @Override
        public FireAttempt placeFire(HappyGhast ghast, Vec3 offset) {
            ServerLevel serverLevel = (ServerLevel) ghast.level();
            if (!serverLevel.getGameRules().get(GameRules.MOB_GRIEFING)) {
                return FireAttempt.SKIPPED;
            }
            Level level = serverLevel;
            BlockPos candidate = BlockPos.containing(ghast.position().add(offset));
            if (!serverLevel.hasChunkAt(candidate)) {
                return FireAttempt.SKIPPED;
            }
            BlockPos position = serverLevel.getHeightmapPos(
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, candidate);
            if (!level.isEmptyBlock(position)
                    || !BaseFireBlock.canBePlacedAt(level, position, Direction.UP)) {
                return FireAttempt.SKIPPED;
            }
            return level.setBlockAndUpdate(position, BaseFireBlock.getState(level, position))
                    ? FireAttempt.ACCEPTED
                    : FireAttempt.REJECTED;
        }

        @Override
        public void remove(HappyGhast ghast) {
            ghast.discard();
        }
    }

}
