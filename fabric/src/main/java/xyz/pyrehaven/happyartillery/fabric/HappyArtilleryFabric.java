package xyz.pyrehaven.happyartillery.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import xyz.pyrehaven.happyartillery.HappyArtillery;
import xyz.pyrehaven.happyartillery.SavedState;

import java.nio.file.Path;
import java.util.Objects;

/** Fabric start-up: hooks Fabric API events up to Happy Artillery. */
public final class HappyArtilleryFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        HappyArtillery.start(FabricLoader.getInstance().getConfigDir(), FabricRegistrar.INSTANCE);
    }

    enum FabricRegistrar implements HappyArtillery.Registrar {
        INSTANCE;

        @Override
        public void registerSavedState() {
            FabricSavedState.INSTANCE.register();
            SavedState.install(FabricSavedState.INSTANCE);
        }

        @Override
        public void registerUseBlock() {
            UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                    HappyArtillery.onUseBlock(player, hand));
        }

        @Override
        public void registerUseItem() {
            UseItemCallback.EVENT.register((player, level, hand) ->
                    HappyArtillery.onUseItem(player, hand));
        }

        @Override
        public void registerUseEntity() {
            UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                    HappyArtillery.onUseEntity(player, hand, entity));
        }

        @Override
        public void registerGhastLoad() {
            ServerEntityEvents.ENTITY_LOAD.register((entity, level) ->
                    HappyArtillery.onGhastLoaded(entity));
        }

        @Override
        public void registerPlayerAvailable() {
            ServerPlayConnectionEvents.JOIN.register((listener, sender, server) ->
                    HappyArtillery.onPlayerJoined(listener.getPlayer()));
            ServerPlayConnectionEvents.DISCONNECT.register((listener, server) ->
                    HappyArtillery.onPlayerLeft(listener.getPlayer()));
        }

        @Override
        public void registerPlayerTick() {
            ServerTickEvents.END_SERVER_TICK.register(HappyArtillery::onServerTick);
        }

        @Override
        public void registerServerStop() {
            ServerLifecycleEvents.SERVER_STOPPED.register(server -> HappyArtillery.onServerStopped());
        }

        @Override
        public void registerReload(Path configPath) {
            CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                    HappyArtillery.registerCommands(dispatcher, configPath));
        }

        @Override
        public void registerConfigValidation(Runnable validation) {
            Objects.requireNonNull(validation, "validation");
            ServerLifecycleEvents.SERVER_STARTED.register(server -> validation.run());
        }
    }
}
