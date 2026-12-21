package com.awesomeshot5051.easyfarms.client;

import com.awesomeshot5051.easyfarms.EasyFarms;
import com.awesomeshot5051.easyfarms.registry.ModDataComponents;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * The built-in datapack cards each have their own texture. 1.21.1 has no item definitions, so the blank card's model picks one
 * through an item property: {@code easy_farms:card} is the 1-based position of the card's id in {@link #CARDS} (0 = a card from an addon).
 */
public final class CardModels {
    public static final ResourceLocation PROPERTY = ResourceLocation.fromNamespaceAndPath(EasyFarms.MODID, "card");
    /** Card ids that have a texture {@code item/card_<id>}; the order is the property value, so only ever append. */
    public static final List<String> CARDS = List.of("lucky", "plunder", "yield", "eco", "tool_restock", "input_feed", "fuel", "potion_bottler", "ae2_importer");

    private CardModels() {
    }

    /** The item property's value: 1-based position of the stack's card among {@link #CARDS}, 0 for any other card. */
    public static float value(net.minecraft.world.item.ItemStack stack) {
        ResourceLocation card = stack.get(ModDataComponents.CARD.get());
        if (card == null || !card.getNamespace().equals(EasyFarms.MODID)) return 0F;
        return CARDS.indexOf(card.getPath()) + 1;
    }
}
