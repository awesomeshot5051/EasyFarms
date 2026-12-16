package com.awesomeshot5051.easyfarms;

import com.awesomeshot5051.easyfarms.client.CardTooltips;
import com.awesomeshot5051.easyfarms.client.ClientCommon;
import com.awesomeshot5051.easyfarms.client.ClientRecipes;
import com.awesomeshot5051.easyfarms.client.FarmRenderer;
import com.awesomeshot5051.easyfarms.client.FarmScreen;
import com.awesomeshot5051.easyfarms.client.FarmCatalystScreen;
import com.awesomeshot5051.easyfarms.client.FarmUpgradeScreen;
import com.awesomeshot5051.easyfarms.client.SecretSync;
import com.awesomeshot5051.easyfarms.gui.ModMenus;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.recipe.v1.sync.ClientRecipeSynchronizedEvent;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.world.level.block.Block;

import java.util.List;
import java.util.function.Supplier;

/** Client side. The settings screen is shown through Mod Menu (see compat.modmenu). */
@Environment(EnvType.CLIENT)
public class EasyFarmsFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientCommon.init();
        com.awesomeshot5051.easyfarms.platform.FabricPlatform.registerClientReceivers();
        // 26.4: renderers and screens are client registries, keyed by the id of the block entity type / menu type they belong to.
        Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER, BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(EasyFarms.FARM_BE.get()),
                (BlockEntityRendererProvider<com.awesomeshot5051.easyfarms.farm.FarmBlockEntity, com.awesomeshot5051.easyfarms.client.FarmRenderState>) FarmRenderer::new);
        screen(ModMenus.FARM.get(), FarmScreen::new);
        screen(ModMenus.FARM_UPGRADES.get(), FarmUpgradeScreen::new);
        screen(ModMenus.FARM_CATALYSTS.get(), FarmCatalystScreen::new);
        screen(ModMenus.FARM_FILTER.get(), com.awesomeshot5051.easyfarms.client.FarmFilterScreen::new);
        screen(ModMenus.FARM_CRAFTING.get(), com.awesomeshot5051.easyfarms.client.FarmCraftingScreen::new);
        screen(ModMenus.CARD_FREQUENCY.get(), com.awesomeshot5051.easyfarms.client.CardFrequencyScreen::new);

        Block[] farms = EasyFarms.FARM_BLOCKS.values().stream().map(Supplier::get).toArray(Block[]::new);
        BlockColorRegistry.register(List.of(ClientCommon.FLOOR_TINT), farms);

        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> CardTooltips.addTo(stack, lines));
        ClientTickEvents.END_CLIENT_TICK.register(client -> SecretSync.onClientTick());
        ClientRecipeSynchronizedEvent.EVENT.register((client, recipes) -> ClientRecipes.set(recipes.recipes()));
    }

    private static <M extends AbstractContainerMenu, U extends Screen & MenuAccess<M>> void screen(MenuType<M> type, MenuScreens.ScreenConstructor<M, U> constructor) {
        Registry.register(BuiltInClientRegistries.MENU_SCREEN, BuiltInRegistries.MENU.getKey(type), constructor);
    }
}
