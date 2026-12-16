package com.awesomeshot5051.easyfarms.client;

import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Small helpers over the 26.4 tooltip API (the component-list overload now takes an optional image). */
final class Tooltips {
    private Tooltips() {}

    static void set(GuiGraphicsExtractor g, Font font, List<Component> lines, int x, int y) {
        g.setTooltipForNextFrame(font, lines, Optional.empty(), x, y);
    }
}
