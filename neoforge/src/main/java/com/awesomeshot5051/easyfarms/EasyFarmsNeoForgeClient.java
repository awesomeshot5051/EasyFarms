package com.awesomeshot5051.easyfarms;

import com.awesomeshot5051.easyfarms.client.ClientCommon;
import com.awesomeshot5051.easyfarms.client.ConfigScreen;
import com.awesomeshot5051.easyfarms.client.FarmRenderer;
import com.awesomeshot5051.easyfarms.client.FarmScreen;
import com.awesomeshot5051.easyfarms.client.FarmCatalystScreen;
import com.awesomeshot5051.easyfarms.client.FarmUpgradeScreen;
import com.awesomeshot5051.easyfarms.gui.ModMenus;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import java.util.function.Supplier;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

import java.util.List;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = EasyFarms.MODID, dist = Dist.CLIENT)
public class EasyFarmsNeoForgeClient {
    public EasyFarmsNeoForgeClient(IEventBus modBus, ModContainer container) {
        ClientCommon.init();
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new ConfigScreen(parent));
        modBus.addListener(EasyFarmsNeoForgeClient::registerColors);
        registerClientRegistries(modBus);
    }

    // 26.4: renderers and screens are client registries, filled through dependent deferred registers keyed by the common object.
    private static void registerClientRegistries(IEventBus modBus) {
        var renderers = DependentDeferredRegister.createBlockEntityRenderers(EasyFarms.MODID);
        renderers.registerRenderer(holder(EasyFarms.FARM_BE), FarmRenderer::new);
        renderers.register(modBus);

        var screens = DependentDeferredRegister.createMenuScreens(EasyFarms.MODID);
        screen(screens, ModMenus.FARM, FarmScreen::new);
        screen(screens, ModMenus.FARM_UPGRADES, FarmUpgradeScreen::new);
        screen(screens, ModMenus.FARM_CATALYSTS, FarmCatalystScreen::new);
        screen(screens, ModMenus.FARM_FILTER, com.awesomeshot5051.easyfarms.client.FarmFilterScreen::new);
        screen(screens, ModMenus.FARM_CRAFTING, com.awesomeshot5051.easyfarms.client.FarmCraftingScreen::new);
        screen(screens, ModMenus.CARD_FREQUENCY, com.awesomeshot5051.easyfarms.client.CardFrequencyScreen::new);
        screens.register(modBus);
    }

    /** The common registry entries are NeoForge deferred holders at runtime. */
    @SuppressWarnings("unchecked")
    private static <A, B extends A> DeferredHolder<A, B> holder(Supplier<B> supplier) {
        return (DeferredHolder<A, B>) (Object) supplier;
    }

    private static <M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> void screen(
            DependentDeferredRegister.MenuScreen register, Supplier<MenuType<M>> menu, MenuScreens.ScreenConstructor<M, S> constructor) {
        register.registerScreen(holder(menu), constructor);
    }

    private static void registerColors(RegisterColorHandlersEvent.BlockTintSources event) {
        event.register(List.of(ClientCommon.FLOOR_TINT), EasyFarms.FARM_BLOCKS.values().stream().map(b -> (Block) b.get()).toArray(Block[]::new));
    }
}
