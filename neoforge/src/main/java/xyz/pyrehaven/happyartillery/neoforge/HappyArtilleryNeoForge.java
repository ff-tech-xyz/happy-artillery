package xyz.pyrehaven.happyartillery.neoforge;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import xyz.pyrehaven.happyartillery.HappyArtillery;
import xyz.pyrehaven.happyartillery.SavedState;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/** NeoForge start-up: hooks NeoForge's events up to Happy Artillery, the same ones Fabric uses. */
@Mod("happy_artillery")
public final class HappyArtilleryNeoForge {
    public HappyArtilleryNeoForge(IEventBus modBus) {
        HappyArtillery.start(FMLPaths.CONFIGDIR.get(), new NeoForgeRegistrar(modBus, NeoForge.EVENT_BUS));
    }

    private record NeoForgeRegistrar(IEventBus modBus, IEventBus gameBus) implements HappyArtillery.Registrar {
        @Override
        public void registerSavedState() {
            NeoForgeSavedState.register(modBus);
            SavedState.install(NeoForgeSavedState.INSTANCE);
        }

        @Override
        public void registerUseBlock() {
            listen(PlayerInteractEvent.RightClickBlock.class, event -> cancelUnlessPass(event,
                    HappyArtillery.onUseBlock(event.getEntity(), event.getHand()),
                    event::setCancellationResult));
        }

        @Override
        public void registerUseItem() {
            listen(PlayerInteractEvent.RightClickItem.class, event -> cancelUnlessPass(event,
                    HappyArtillery.onUseItem(event.getEntity(), event.getHand()),
                    event::setCancellationResult));
        }

        @Override
        public void registerUseEntity() {
            listen(PlayerInteractEvent.EntityInteract.class, event -> cancelUnlessPass(event,
                    HappyArtillery.onUseEntity(event.getEntity(), event.getHand(), event.getTarget()),
                    event::setCancellationResult));
            listenToEntityInteractSpecific();
        }

        /**
         * NeoForge 26.1 to 26.1.2 also report the "click at a position" (armor stands act on it) as
         * PlayerInteractEvent.EntityInteractSpecific, before EntityInteract. Fabric's UseEntityCallback
         * covers both, so this does the same. NeoForge 26.2 and later removed that event (EntityInteract
         * carries the position), and the jar is built against 26.3, so it is found by name at start-up
         * and skipped when absent. A second event in the same tick is a harmless repeat: Controls
         * only counts one control click per tick, exactly as when Fabric fires both of its clicks.
         */
        @SuppressWarnings({"unchecked", "rawtypes"})
        private void listenToEntityInteractSpecific() {
            Class<?> type;
            java.lang.invoke.MethodHandle getTarget;
            java.lang.invoke.MethodHandle setResult;
            try {
                type = Class.forName(PlayerInteractEvent.class.getName() + "$EntityInteractSpecific");
                var lookup = java.lang.invoke.MethodHandles.publicLookup();
                getTarget = lookup.findVirtual(type, "getTarget",
                        java.lang.invoke.MethodType.methodType(net.minecraft.world.entity.Entity.class));
                setResult = lookup.findVirtual(type, "setCancellationResult",
                        java.lang.invoke.MethodType.methodType(void.class, InteractionResult.class));
            } catch (ReflectiveOperationException absent) {
                return; // NeoForge 26.2 or later: EntityInteract already covers it.
            }
            Consumer<PlayerInteractEvent> listener = event -> {
                try {
                    var target = (net.minecraft.world.entity.Entity) getTarget.invoke(event);
                    cancelUnlessPass((ICancellableEvent) event,
                            HappyArtillery.onUseEntity(event.getEntity(), event.getHand(), target),
                            result -> {
                                try {
                                    setResult.invoke(event, result);
                                } catch (Throwable failure) {
                                    throw new IllegalStateException(failure);
                                }
                            });
                } catch (RuntimeException | Error failure) {
                    throw failure;
                } catch (Throwable failure) {
                    throw new IllegalStateException(failure);
                }
            };
            gameBus.addListener((Class) type, (Consumer) listener);
        }

        @Override
        public void registerGhastLoad() {
            listen(EntityJoinLevelEvent.class, event -> {
                if (event.getLevel() instanceof ServerLevel) {
                    HappyArtillery.onGhastLoaded(event.getEntity());
                }
            });
        }

        @Override
        public void registerPlayerAvailable() {
            listen(PlayerEvent.PlayerLoggedInEvent.class, event -> {
                if (event.getEntity() instanceof ServerPlayer player) {
                    HappyArtillery.onPlayerJoined(player);
                }
            });
            listen(PlayerEvent.PlayerLoggedOutEvent.class, event -> {
                if (event.getEntity() instanceof ServerPlayer player) {
                    HappyArtillery.onPlayerLeft(player);
                }
            });
        }

        @Override
        public void registerPlayerTick() {
            listen(ServerTickEvent.Post.class, event -> HappyArtillery.onServerTick(event.getServer()));
        }

        @Override
        public void registerServerStop() {
            listen(ServerStoppedEvent.class, event -> HappyArtillery.onServerStopped());
        }

        @Override
        public void registerReload(Path configPath) {
            listen(RegisterCommandsEvent.class, event ->
                    HappyArtillery.registerCommands(event.getDispatcher(), configPath));
        }

        @Override
        public void registerConfigValidation(Runnable validation) {
            Objects.requireNonNull(validation, "validation");
            listen(ServerStartedEvent.class, event -> validation.run());
        }

        private <E extends net.neoforged.bus.api.Event> void listen(Class<E> type, Consumer<E> listener) {
            gameBus.addListener(type, listener);
        }

        /** Same rule as Fabric's callbacks: PASS lets vanilla carry on, any other result stops it. */
        private static void cancelUnlessPass(
                ICancellableEvent event, InteractionResult result, Consumer<InteractionResult> setResult) {
            if (result != InteractionResult.PASS) {
                setResult.accept(result);
                event.setCanceled(true);
            }
        }
    }
}
