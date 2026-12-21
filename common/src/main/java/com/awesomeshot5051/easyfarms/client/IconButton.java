package com.awesomeshot5051.easyfarms.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A small square button showing an item as its icon, with an optional coloured dot in the corner (a mode indicator). */
public class IconButton extends Button {
    private ItemStack icon;
    private int dot;

    public IconButton(int x, int y, ItemStack icon, Component tooltip, OnPress onPress) {
        super(x, y, 14, 14, Component.empty(), onPress, narration -> Component.translatable("gui.narrate.button", tooltip));
        this.icon = icon;
        setTooltip(net.minecraft.client.gui.components.Tooltip.create(tooltip));
    }

    /** ARGB colour of the dot in the bottom right corner; 0 = no dot. */
    public void setDot(int argb) {
        this.dot = argb;
    }

    public void setIcon(ItemStack icon) {
        this.icon = icon;
    }

    public void setTooltipText(Component text) {
        setTooltip(net.minecraft.client.gui.components.Tooltip.create(text));
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderWidget(g, mouseX, mouseY, partialTick);
        // items are 16x16: draw at the button's top-left, one pixel in, scaled to fit the 14x14 face
        g.pose().pushPose();
        g.pose().translate(getX() + 1, getY() + 1, 0);
        g.pose().scale(0.8125f, 0.8125f, 1f);
        g.renderItem(icon, 0, 0);
        g.pose().popPose();
        if (dot != 0) {
            int x = getX() + getWidth() - 5, y = getY() + getHeight() - 5;
            g.fill(x - 1, y - 1, x + 4, y + 4, 0xFF000000);
            g.fill(x, y, x + 3, y + 3, dot);
        }
    }
}
