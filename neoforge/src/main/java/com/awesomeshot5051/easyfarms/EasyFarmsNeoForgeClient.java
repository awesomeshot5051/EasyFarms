package com.awesomeshot5051.easyfarms;

import com.awesomeshot5051.easyfarms.client.ClientCommon;
import com.awesomeshot5051.easyfarms.client.ConfigScreen;
import com.awesomeshot5051.easyfarms.client.FarmItemRenderer;
import com.awesomeshot5051.easyfarms.client.FarmRenderer;
import com.awesomeshot5051.easyfarms.client.FarmScreen;
import com.awesomeshot5051.easyfarms.client.FarmCatalystScreen;
import com.awesomeshot5051.easyfarms.client.FarmUpgradeScreen;
import com.awesomeshot5051.easyfarms.gui.ModMenus;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = EasyFarms.MODID, dist = Dist.CLIENT)
public class EasyFarmsNeoForgeClient {
    private static BlockEntityWithoutLevelRenderer itemRenderer;

    public EasyFarmsNeoForgeClient(IEventBus modBus, ModContainer container) {
        ClientCommon.init();
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new ConfigScreen(parent));
        modBus.addListener(EasyFarmsNeoForgeClient::registerRenderers);
        modBus.addListener(EasyFarmsNeoForgeClient::registerExtensions);
        modBus.addListener(EasyFarmsNeoForgeClient::registerScreens);
        modBus.addListener(EasyFarmsNeoForgeClient::registerColors);
        modBus.addListener((net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) -> event.enqueueWork(() ->
                net.minecraft.client.renderer.item.ItemProperties.register(com.awesomeshot5051.easyfarms.registry.ModItems.UPGRADE_CARD.get(),
                        com.awesomeshot5051.easyfarms.client.CardModels.PROPERTY, (stack, level, entity, seed) -> com.awesomeshot5051.easyfarms.client.CardModels.value(stack))));
        // Create's Ponder is optional: the scene plugin class is only touched while it is loaded
        if (net.neoforged.fml.ModList.get().isLoaded("ponder")) {
            modBus.addListener((net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) ->
                    event.enqueueWork(com.awesomeshot5051.easyfarms.compat.ponder.EasyFarmsPonderPlugin::register));
        }
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(EasyFarms.FARM_BE.get(), FarmRenderer::new);
    }

    private static void registerColors(RegisterColorHandlersEvent.Block event) {
        event.register(ClientCommon::farmTint, EasyFarms.FARM_BLOCKS.values().stream().map(b -> (Block) b.get()).toArray(Block[]::new));
    }

    private static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.FARM.get(), FarmScreen::new);
        event.register(ModMenus.FARM_UPGRADES.get(), FarmUpgradeScreen::new);
        event.register(ModMenus.FARM_CATALYSTS.get(), FarmCatalystScreen::new);
        event.register(ModMenus.FARM_FILTER.get(), com.awesomeshot5051.easyfarms.client.FarmFilterScreen::new);
        event.register(ModMenus.FARM_CRAFTING.get(), com.awesomeshot5051.easyfarms.client.FarmCraftingScreen::new);
        event.register(ModMenus.CARD_FREQUENCY.get(), com.awesomeshot5051.easyfarms.client.CardFrequencyScreen::new);
    }

    private static void registerExtensions(RegisterClientExtensionsEvent event) {
        IClientItemExtensions extension = new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (itemRenderer == null) {
                    Minecraft mc = Minecraft.getInstance();
                    itemRenderer = new BlockEntityWithoutLevelRenderer(mc.getBlockEntityRenderDispatcher(), mc.getEntityModels()) {
                        @Override
                        public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffer, int light, int overlay) {
                            FarmItemRenderer.render(stack, pose, buffer, light, overlay);
                        }
                    };
                }
                return itemRenderer;
            }
        };
        EasyFarms.FARM_BLOCKS.values().forEach(b -> event.registerItem(extension, b.get().asItem()));
    }
}
