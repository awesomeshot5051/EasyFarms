package com.awesomeshot5051.easyfarms.client;

import com.awesomeshot5051.easyfarms.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A small settings screen over {@link Config}, used by loaders that have no config screen of their own for it
 * (NeoForge's built-in one reads its own spec type). A value outside its range is shown in red and not saved.
 */
public class ConfigScreen extends Screen {
    private record Row(Config.Value<?> value, EditBox box) {
    }

    private static final int ROW_HEIGHT = 30;
    private static final int TOP = 40;
    private static final int BAR_WIDTH = 6;

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    /** How far the list is scrolled, in pixels (0 = top). */
    private double scroll;
    private boolean draggingBar;

    public ConfigScreen(Screen parent) {
        super(Component.translatable("gui.easy_farms.config"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rows.clear();
        for (Config.Value<?> value : Config.values()) {
            EditBox box = new EditBox(font, width / 2 + 10, 0, 100, 20, Component.literal(value.displayName()));
            box.setValue(String.valueOf(value.get()));
            box.setResponder(text -> box.setTextColor(value.trySet(text) ? 0xE0E0E0 : 0xFF5555));
            addRenderableWidget(box);
            rows.add(new Row(value, box));
        }
        layoutRows();
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            Config.save();
            onClose();
        }).bounds(width / 2 - 105, height - 30, 100, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> {
            Config.revertAll();
            onClose();
        }).bounds(width / 2 + 5, height - 30, 100, 20).build());
    }

    private int viewBottom() {
        return height - 40;
    }

    private int maxScroll() {
        return Math.max(0, rows.size() * ROW_HEIGHT - (viewBottom() - TOP));
    }

    /** Puts each row where the scroll offset says; rows outside the list area are hidden so they cannot be clicked. */
    private void layoutRows() {
        scroll = Math.max(0, Math.min(maxScroll(), scroll));
        for (int i = 0; i < rows.size(); i++) {
            EditBox box = rows.get(i).box();
            int y = TOP + 5 + i * ROW_HEIGHT - (int) scroll;
            box.setY(y);
            boolean visible = y >= TOP - 5 && y + box.getHeight() <= viewBottom() + 5;
            box.setVisible(visible);
            box.active = visible;
        }
    }

    private boolean overBar(double mouseX, double mouseY) {
        return maxScroll() > 0 && mouseX >= width / 2 + 125 && mouseX <= width / 2 + 125 + BAR_WIDTH && mouseY >= TOP && mouseY <= viewBottom();
    }

    private void dragBarTo(double mouseY) {
        double fraction = (mouseY - TOP) / (double) (viewBottom() - TOP);
        scroll = fraction * maxScroll();
        layoutRows();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll() > 0) {
            scroll -= scrollY * 15;
            layoutRows();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0 && overBar(event.x(), event.y())) {
            draggingBar = true;
            dragBarTo(event.y());
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double dragX, double dragY) {
        if (draggingBar) {
            dragBarTo(event.y());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        draggingBar = false;
        return super.mouseReleased(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        int mouseX = graphics.mouseX(), mouseY = graphics.mouseY();
        graphics.centeredText(font, title, width / 2, 15, 0xFFFFFFFF);
        // the scroll bar: a track, and a handle as tall as the visible share of the list
        if (maxScroll() > 0) {
            int trackHeight = viewBottom() - TOP;
            int handle = Math.max(20, trackHeight * trackHeight / (trackHeight + maxScroll()));
            int handleY = TOP + (int) ((trackHeight - handle) * (scroll / maxScroll()));
            int x = width / 2 + 125;
            graphics.fill(x, TOP, x + BAR_WIDTH, viewBottom(), 0xFF202020);
            graphics.fill(x, handleY, x + BAR_WIDTH, handleY + handle, draggingBar || overBar(mouseX, mouseY) ? 0xFFC0C0C0 : 0xFF808080);
        }
        for (Row row : rows) {
            if (!row.box().isVisible()) continue;
            graphics.text(font, row.value().displayName(), width / 2 - 150, row.box().getY() + 6, 0xFFFFFFFF);
            if (row.box().isHovered()) {
                var tip = new ArrayList<net.minecraft.util.FormattedCharSequence>();
                for (String line : row.value().comment()) tip.addAll(font.split(Component.literal(line), 200));
                tip.addAll(font.split(Component.literal("Range: " + row.value().min() + " ~ " + row.value().max()).withStyle(ChatFormatting.GRAY), 200));
                graphics.setTooltipForNextFrame(tip, mouseX, mouseY);
            }
        }
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
