package com.awesomeshot5051.easyfarms.platform;

import com.mojang.serialization.Codec;
import net.minecraft.core.Registry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

import java.nio.file.Path;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Everything the shared code needs from the mod loader. One implementation per loader, found through
 * {@link java.util.ServiceLoader} (see {@link Services}).
 */
public interface IPlatform {
    /** Creates menus from the data the server sends when it opens them. */
    @FunctionalInterface
    interface MenuFactory<M extends AbstractContainerMenu, D> {
        M create(int containerId, Inventory inventory, D data);
    }

    /** Builds the menu on the server. */
    @FunctionalInterface
    interface ServerMenuFactory {
        AbstractContainerMenu create(int containerId, Inventory inventory, Player player);
    }

    String loaderName();

    /** True if an energy API (NeoForge FE, Fabric Team Reborn Energy) is available, so the Powered card can work. */
    boolean energyAvailable();

    boolean isModLoaded(String modId);

    /**
     * Registers a server-to-client payload. {@code clientHandler} runs on the client when it arrives. (On Fabric the handler is attached
     * when the client entrypoint calls {@code FabricPlatform.registerClientReceivers()}.)
     */
    <T extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> void registerClientboundPayload(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<T> type, StreamCodec<RegistryFriendlyByteBuf, T> codec,
            java.util.function.Consumer<T> clientHandler);

    /** Sends a payload to one player. */
    void sendToPlayer(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload);

    /** Offers a stack to the item container at {@code pos}, reached from {@code side}. Returns what did not fit (the whole stack if there is no container). */
    net.minecraft.world.item.ItemStack insertItem(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos,
                                                  net.minecraft.core.Direction side, net.minecraft.world.item.ItemStack stack);

    /**
     * Takes up to {@code max} items out of the item container at {@code pos}, reached from {@code side}, from the first stack the filter accepts.
     * Returns what was taken (empty if there is no container or nothing matched).
     */
    net.minecraft.world.item.ItemStack extractItem(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos,
                                                   net.minecraft.core.Direction side, java.util.function.Predicate<net.minecraft.world.item.ItemStack> filter, int max);

    /** Furnace burn time of a stack in ticks (0 = not a fuel). The loader asks its own fuel API so other mods' fuels count. */
    int burnTime(net.minecraft.server.level.ServerLevel level, net.minecraft.world.item.ItemStack stack);

    /** Offers a fluid to the tank at {@code pos}, reached from {@code side}. Returns the millibuckets it took. */
    int insertFluid(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction side,
                    Identifier fluid, int millibuckets);

    /** Directory that holds config files, e.g. {@code config/}. */
    Path configDir();

    /**
     * Registers an object. Fabric registers it immediately; NeoForge when its registry event fires. Either way
     * the returned supplier is valid once registration is done.
     */
    <T> Supplier<T> register(ResourceKey<? extends Registry<? super T>> registry, String name, Supplier<? extends T> factory);

    /** Registers a block. The properties already carry the block's registry id (required since 26.1). */
    <B extends net.minecraft.world.level.block.Block> Supplier<B> registerBlock(String name, java.util.function.Function<net.minecraft.world.level.block.state.BlockBehaviour.Properties, B> factory);

    /** Registers an item. The properties already carry the item's registry id (required since 26.1). */
    <I extends net.minecraft.world.item.Item> Supplier<I> registerItem(String name, java.util.function.Function<net.minecraft.world.item.Item.Properties, I> factory);

    /**
     * Registers a creative tab. {@code contents} fills it; the loader supplies the item output (its type is not
     * accessible to common code).
     */
    Supplier<net.minecraft.world.item.CreativeModeTab> registerCreativeTab(String name, Component title, Supplier<net.minecraft.world.item.ItemStack> icon,
                                                                          java.util.function.BiConsumer<net.minecraft.core.HolderLookup.Provider, java.util.function.Consumer<net.minecraft.world.item.ItemStack>> contents);

    /** A block entity type for the given blocks (the vanilla constructor is not accessible to common code). */
    <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityType<T> createBlockEntityType(
            java.util.function.BiFunction<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState, T> factory,
            Set<net.minecraft.world.level.block.Block> blocks);

    /** Creates an easy_farms registry that is synced to clients. Call before registering entries into it. */
    <T> Registry<T> createSyncedRegistry(ResourceKey<Registry<T>> key);

    /** A datapack registry that is also sent to clients. */
    <T> void registerSyncedDatapackRegistry(ResourceKey<Registry<T>> key, Codec<T> codec);

    /** A menu type whose screen is opened with extra data (see {@link #openMenu}). */
    <M extends AbstractContainerMenu, D> MenuType<M> createMenuType(MenuFactory<M, D> factory, StreamCodec<RegistryFriendlyByteBuf, D> codec);

    /** Opens a menu for the player, sending {@code data} to the client. */
    <D> void openMenu(ServerPlayer player, Component title, D data, StreamCodec<RegistryFriendlyByteBuf, D> codec, ServerMenuFactory factory);

    /** The secret recipes this player has discovered (saved, kept on death, synced to the player's own client). */
    Set<Identifier> discoveredSecrets(Player player);

    void setDiscoveredSecrets(Player player, Set<Identifier> secrets);
}
