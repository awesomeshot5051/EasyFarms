package com.awesomeshot5051.easyfarms.client;

import com.awesomeshot5051.easyfarms.farm.DropEntry;
import com.awesomeshot5051.easyfarms.farm.FarmKind;
import com.awesomeshot5051.easyfarms.recipe.FarmRecipe;
import com.awesomeshot5051.easyfarms.recipe.ModRecipes;
import com.awesomeshot5051.easyfarms.recipe.SizedIngredient;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * An in-game recipe browser for one kind of farm, for players without JEI or EMI: a searchable list of every recipe on the left, and on the right
 * the selected recipe's inputs, tool, time, requirements and drops (with counts and chances). Opened from the book button on a farm's screen.
 */
public class RecipeBrowserScreen extends Screen {
    private static final int W = 360, H = 200;
    private static final int LIST_X = 8, LIST_Y = 40, ROW_H = 20, ROWS = 7, LIST_W = 160;
    private static final int DETAIL_X = 176;

    private final Screen parent;
    private final FarmKind kind;
    /** Recipes that make the same thing (the same listed name) share one entry; the page shows each as a variant. */
    private record Group(List<RecipeHolder<FarmRecipe>> variants) {
        RecipeHolder<FarmRecipe> first() {
            return variants.get(0);
        }
    }

    private final List<Group> all = new ArrayList<>();
    private final List<Group> shown = new ArrayList<>();
    private int variant;
    private final Map<Identifier, Display> displays = new HashMap<>();
    private final Map<Identifier, String> searchText = new HashMap<>();
    private EditBox search;
    private int scroll, selected = -1;
    private int left, top;
    /** Hover boxes filled while drawing: x, y, w, h and the tooltip lines. */
    private final List<Hover> hovers = new ArrayList<>();

    private record Display(ItemStack icon, Component name) {
    }

    private record Hover(int x, int y, int w, int h, List<Component> lines) {
    }

    public RecipeBrowserScreen(Screen parent, FarmKind kind) {
        super(Component.translatable("gui.easy_farms.recipes.title", Component.translatable("block.easy_farms." + kind.id())));
        this.parent = parent;
        this.kind = kind;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        all.clear();
        Map<String, List<RecipeHolder<FarmRecipe>>> grouped = new java.util.LinkedHashMap<>();
        List<RecipeHolder<FarmRecipe>> recipes = new ArrayList<>(ClientRecipes.of(ModRecipes.TYPES_BY_KIND.get(kind).get()));
        recipes.removeIf(h -> h.value().secret());
        recipes.sort((a, b) -> a.id().identifier().toString().compareTo(b.id().identifier().toString()));
        // A Liquid Farm recipe is grouped by the fluid it makes (a potion's stages share a name in vanilla, but are different potions); the others by name.
        for (RecipeHolder<FarmRecipe> holder : recipes) {
            String key = holder.value().fluid().map(f -> "fluid:" + f.fluid()).orElseGet(() -> display(holder).name().getString());
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(holder);
        }
        for (List<RecipeHolder<FarmRecipe>> variants : grouped.values()) all.add(new Group(variants));
        all.sort((a, b) -> display(a.first()).name().getString().compareToIgnoreCase(display(b.first()).name().getString()));
        search = new EditBox(font, left + LIST_X, top + 22, LIST_W, 14, Component.translatable("gui.easy_farms.recipes.search"));
        search.setHint(Component.translatable("gui.easy_farms.recipes.search"));
        search.setResponder(text -> refilter());
        addRenderableWidget(search);
        refilter();
    }

    private void refilter() {
        String query = search == null ? "" : search.getValue().toLowerCase(Locale.ROOT).trim();
        shown.clear();
        for (Group group : all) {
            boolean match = query.isEmpty();
            for (RecipeHolder<FarmRecipe> holder : group.variants()) match |= searchable(holder).contains(query);
            if (match) shown.add(group);
        }
        scroll = Math.max(0, Math.min(scroll, Math.max(0, shown.size() - ROWS)));
        if (selected >= shown.size()) selected = shown.isEmpty() ? -1 : 0;
        variant = 0;
    }

    /** The recipe's name, its drops and its inputs, lower case, so the search box finds a recipe by what it makes or what goes in. */
    private String searchable(RecipeHolder<FarmRecipe> holder) {
        return searchText.computeIfAbsent(holder.id().identifier(), id -> {
            FarmRecipe r = holder.value();
            StringBuilder text = new StringBuilder(display(holder).name().getString());
            for (DropEntry drop : r.drops()) {
                Item item = BuiltInRegistries.ITEM.getValue(drop.item());
                if (item != Items.AIR) text.append(' ').append(new ItemStack(item).getHoverName().getString());
                for (var entry : drop.lootTable().map(LootPreviewClient::get).orElse(List.of())) {
                    Item loot = BuiltInRegistries.ITEM.getValue(entry.item());
                    if (loot != Items.AIR) text.append(' ').append(new ItemStack(loot).getHoverName().getString());
                }
            }
            for (SizedIngredient input : r.inputs()) input.stacks().forEach(st -> text.append(' ').append(st.getHoverName().getString()));
            return text.toString().toLowerCase(Locale.ROOT);
        });
    }

    /** What stands for a recipe in the list: its first real drop, else its fluid, else its visual block. */
    private Display display(RecipeHolder<FarmRecipe> holder) {
        return displays.computeIfAbsent(holder.id().identifier(), id -> {
            FarmRecipe r = holder.value();
            for (DropEntry drop : r.drops()) {
                Item item = BuiltInRegistries.ITEM.getValue(drop.item());
                if (item != Items.AIR) return new Display(new ItemStack(item), new ItemStack(item).getHoverName());
                if (drop.lootTable().isPresent()) {
                    for (var entry : LootPreviewClient.get(drop.lootTable().get())) {
                        Item loot = BuiltInRegistries.ITEM.getValue(entry.item());
                        if (loot != Items.AIR) return new Display(new ItemStack(loot), Component.translatable("gui.easy_farms.recipes.loot", new ItemStack(loot).getHoverName()));
                    }
                }
            }
            if (r.fluid().isPresent()) {
                Identifier fluid = r.fluid().get().fluid();
                var level = minecraft == null ? null : minecraft.level;
                var container = level == null ? null : com.awesomeshot5051.easyfarms.tier.FluidContainer.of(level.registryAccess(), fluid);
                ItemStack icon = container != null ? container.filledStack() : new ItemStack(BuiltInRegistries.FLUID.getValue(fluid).getBucket());
                return new Display(icon.isEmpty() ? new ItemStack(Items.BUCKET) : icon, FluidTint.name(fluid));
            }
            Item visual = BuiltInRegistries.ITEM.getValue(r.visual().target());
            if (visual != Items.AIR) return new Display(new ItemStack(visual), new ItemStack(visual).getHoverName());
            return new Display(new ItemStack(Items.BARRIER), Component.literal(id.getPath()));
        });
    }

    private static ItemStack cycle(List<ItemStack> stacks) {
        if (stacks.isEmpty()) return ItemStack.EMPTY;
        return stacks.get((int) ((System.currentTimeMillis() / 1000) % stacks.size()));
    }

    private int maxScroll() {
        return Math.max(0, shown.size() - ROWS);
    }

    /** The wheel scrolls the list from anywhere over the panel (it used to need the pointer exactly over the list). */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        double amount = Math.abs(scrollY) > Math.abs(scrollX) ? scrollY : scrollX;
        if (amount != 0 && mouseX >= left && mouseX < left + W && mouseY >= top && mouseY < top + H) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (amount > 0 ? 1 : -1)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private boolean draggingBar;

    private boolean overBar(double mouseX, double mouseY) {
        return shown.size() > ROWS && mouseX >= left + LIST_X + LIST_W && mouseX < left + LIST_X + LIST_W + 9
                && mouseY >= top + LIST_Y && mouseY < top + LIST_Y + ROWS * ROW_H;
    }

    private void dragBarTo(double mouseY) {
        double fraction = (mouseY - top - LIST_Y) / (double) (ROWS * ROW_H);
        scroll = Math.max(0, Math.min(maxScroll(), (int) Math.round(fraction * maxScroll())));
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

    /** Up and Down move through the list, Page Up and Page Down jump a page (the search box keeps every other key). */
    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int step = switch (event.key()) {
            case 265 -> -1;
            case 264 -> 1;
            case 266 -> -ROWS;
            case 267 -> ROWS;
            default -> 0;
        };
        if (step != 0 && !shown.isEmpty()) {
            selected = Math.max(0, Math.min(shown.size() - 1, (selected < 0 ? 0 : selected) + step));
            variant = 0;
            if (selected < scroll) scroll = selected;
            if (selected >= scroll + ROWS) scroll = selected - ROWS + 1;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0 && overBar(event.x(), event.y())) {
            draggingBar = true;
            dragBarTo(event.y());
            return true;
        }
        if (event.button() == 0 && event.x() >= left + LIST_X && event.x() < left + LIST_X + LIST_W && event.y() >= top + LIST_Y) {
            int row = (int) ((event.y() - top - LIST_Y) / ROW_H);
            if (row >= 0 && row < ROWS && scroll + row < shown.size()) {
                selected = scroll + row;
                variant = 0;
                return true;
            }
        }
        if (event.button() == 0 && selected >= 0 && selected < shown.size()) {
            int count = shown.get(selected).variants().size();
            for (int i = 0; i < count; i++) {
                if (event.x() >= tabX(i) && event.x() < tabX(i) + TAB && event.y() >= tabY(i) && event.y() < tabY(i) + TAB) {
                    variant = i;
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private static final int TAB = 14, TABS_PER_ROW = 10;

    private int tabX(int i) {
        return left + DETAIL_X + (i % TABS_PER_ROW) * (TAB + 1);
    }

    private int tabY(int i) {
        return top + 44 + (i / TABS_PER_ROW) * (TAB + 1);
    }

    private void add(int x, int y, int w, int h, Component... lines) {
        hovers.add(new Hover(x, y, w, h, List.of(lines)));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        g.fill(left, top, left + W, top + H, 0xFF373737);
        g.fill(left + 1, top + 1, left + W - 1, top + H - 1, 0xFFC6C6C6);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        hovers.clear();
        g.text(font, title, left + 8, top + 8, 0xFF404040, false);
        drawList(g, mouseX, mouseY);
        if (selected >= 0 && selected < shown.size()) {
            Group group = shown.get(selected);
            variant = Math.min(variant, group.variants().size() - 1);
            drawDetail(g, group.variants().get(variant), group.variants().size() > 1 ? (group.variants().size() + TABS_PER_ROW - 1) / TABS_PER_ROW : 0, mouseX, mouseY);
        }
        else g.text(font, Component.translatable(shown.isEmpty() ? "gui.easy_farms.recipes.none" : "gui.easy_farms.recipes.pick"), left + DETAIL_X + 4, top + 44, 0xFF606060, false);
        for (Hover hover : hovers) {
            if (mouseX >= hover.x() && mouseX < hover.x() + hover.w() && mouseY >= hover.y() && mouseY < hover.y() + hover.h()) {
                g.setComponentTooltipForNextFrame(font, hover.lines(), mouseX, mouseY);
                break;
            }
        }
    }

    private void drawList(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int x = left + LIST_X, y = top + LIST_Y;
        g.fill(x - 1, y - 1, x + LIST_W + 1, y + ROWS * ROW_H + 1, 0xFF373737);
        g.fill(x, y, x + LIST_W, y + ROWS * ROW_H, 0xFF8B8B8B);
        for (int row = 0; row < ROWS && scroll + row < shown.size(); row++) {
            int index = scroll + row, ry = y + row * ROW_H;
            boolean hover = mouseX >= x && mouseX < x + LIST_W && mouseY >= ry && mouseY < ry + ROW_H;
            if (index == selected) g.fill(x, ry, x + LIST_W, ry + ROW_H, 0xFF5FA05F);
            else if (hover) g.fill(x, ry, x + LIST_W, ry + ROW_H, 0xFFA8A8A8);
            Group group = shown.get(index);
            Display d = display(group.first());
            g.item(d.icon(), x + 2, ry + 2);
            if (group.variants().size() > 1) {
                String n = Integer.toString(group.variants().size());
                g.text(font, n, x + 19 - font.width(n), ry + 11, 0xFFFFFFFF, true);   // how many recipes the entry merges
            }
            // long names (Potion of Fire Resistance (Extended)) wrap onto a second line instead of being cut off
            var lines = font.split(d.name(), LIST_W - 26);
            if (lines.size() == 1) {
                g.text(font, lines.get(0), x + 22, ry + 6, 0xFFFFFFFF, true);
            } else {
                g.text(font, lines.get(0), x + 22, ry + 2, 0xFFFFFFFF, true);
                g.text(font, lines.get(1), x + 22, ry + 11, 0xFFFFFFFF, true);
            }
        }
        if (shown.size() > ROWS) {
            int barH = ROWS * ROW_H, thumb = Math.max(8, barH * ROWS / shown.size());
            int thumbY = y + (barH - thumb) * scroll / (shown.size() - ROWS);
            g.fill(x + LIST_W + 2, y, x + LIST_W + 6, y + barH, 0xFF8B8B8B);
            g.fill(x + LIST_W + 2, thumbY, x + LIST_W + 6, thumbY + thumb, draggingBar ? 0xFF202020 : 0xFF373737);
        }
        g.text(font, Component.translatable("gui.easy_farms.recipes.count", shown.size(), all.size()), x, y + ROWS * ROW_H + 4, 0xFF606060, false);
    }

    private void drawDetail(GuiGraphicsExtractor g, RecipeHolder<FarmRecipe> holder, int tabRows, int mouseX, int mouseY) {
        FarmRecipe r = holder.value();
        int x = left + DETAIL_X, y = top + 22;
        Display d = display(holder);
        g.item(d.icon(), x, y);
        var title = font.split(d.name(), W - DETAIL_X - 28);
        if (title.size() == 1) {
            g.text(font, title.get(0), x + 20, y + 4, 0xFF202020, false);
        } else {
            g.text(font, title.get(0), x + 20, y, 0xFF202020, false);
            g.text(font, title.get(1), x + 20, y + 9, 0xFF202020, false);
        }
        y += 22;
        if (tabRows > 0) {
            // several recipes make this: a tab for each, with what goes in on hover
            List<RecipeHolder<FarmRecipe>> variants = shown.get(selected).variants();
            for (int i = 0; i < variants.size(); i++) {
                int tx = tabX(i), ty = tabY(i);
                g.fill(tx, ty, tx + TAB, ty + TAB, i == variant ? 0xFF5FA05F : 0xFF373737);
                g.fill(tx + 1, ty + 1, tx + TAB - 1, ty + TAB - 1, i == variant ? 0xFF8BD08B : 0xFF8B8B8B);
                String n = Integer.toString(i + 1);
                g.text(font, n, tx + (TAB - font.width(n)) / 2 + 1, ty + 3, 0xFF202020, false);
                List<Component> lines = new ArrayList<>();
                lines.add(Component.translatable("gui.easy_farms.recipes.variant", i + 1, variants.size()).withStyle(ChatFormatting.AQUA));
                for (SizedIngredient input : variants.get(i).value().inputs()) {
                    ItemStack shownInput = input.stacks().findFirst().orElse(ItemStack.EMPTY);
                    if (!shownInput.isEmpty()) lines.add(Component.literal(input.count() > 1 ? input.count() + "x " : "").append(shownInput.getHoverName()).withStyle(ChatFormatting.GRAY));
                }
                hovers.add(new Hover(tx, ty, TAB, TAB, lines));
            }
            y += tabRows * (TAB + 1) + 2;
        }

        g.text(font, Component.translatable("gui.easy_farms.jei.inputs"), x, y, 0xFF404040, false);
        y += 11;
        int ix = x;
        for (SizedIngredient input : r.inputs()) {
            List<ItemStack> stacks = input.stacks().toList();
            slot(g, ix, y);
            ItemStack shownStack = cycle(stacks);
            g.item(shownStack, ix + 1, y + 1);
            if (input.count() > 1) g.text(font, Integer.toString(input.count()), ix + 17 - font.width(Integer.toString(input.count())), y + 10, 0xFFFFFFFF, true);
            add(ix, y, 18, 18, shownStack.getHoverName(), Component.translatable("gui.easy_farms.recipes.input_count", input.count()).withStyle(ChatFormatting.GRAY));
            ix += 20;
        }
        if (r.tool().isPresent()) {
            ix += 8;
            List<ItemStack> tools = new ArrayList<>();
            BuiltInRegistries.ITEM.get(r.tool().get()).ifPresent(set -> set.forEach(h -> tools.add(new ItemStack(h))));
            slot(g, ix, y);
            ItemStack tool = cycle(tools);
            g.item(tool, ix + 1, y + 1);
            List<Component> lines = new ArrayList<>(List.of(Component.translatable("gui.easy_farms.jei.tool").withStyle(ChatFormatting.AQUA), tool.getHoverName()));
            if (r.minTierRank() > 0) lines.add(Component.translatable("gui.easy_farms.jei.min_tier", r.minTierRank()).withStyle(ChatFormatting.GRAY));
            hovers.add(new Hover(ix, y, 18, 18, lines));
        } else {
            g.text(font, Component.translatable("gui.easy_farms.recipes.no_tool"), ix + 8, y + 5, 0xFF606060, false);
        }
        y += 24;

        g.text(font, Component.translatable("gui.easy_farms.jei.time", Math.round(r.baseTicks() / 20.0)), x, y, 0xFF404040, false);
        y += 11;
        List<Component> notes = new ArrayList<>();
        if (r.smeltable()) notes.add(Component.translatable("gui.easy_farms.jei.card_smelter"));
        if (r.nether()) notes.add(Component.translatable("gui.easy_farms.jei.card_nether"));
        r.inscriber().ifPresent(ins -> notes.add(Component.translatable("gui.easy_farms.jei.card_inscriber")));
        r.environment().ifPresent(env -> {
            env.dimension().ifPresent(dim -> notes.add(Component.translatable("gui.easy_farms.jei.dimension", Component.translatable("dimension." + dim.getNamespace() + "." + dim.getPath()))));
            if (!env.blockBelow().isEmpty()) notes.add(Component.translatable("gui.easy_farms.jei.over", String.join(", ", env.blockBelow())));
        });
        if (r.fluidInput().isPresent()) notes.add(Component.translatable("gui.easy_farms.recipes.fluid_input", r.fluidInput().get().amount(), FluidTint.name(r.fluidInput().get().fluid())));
        for (Component note : notes) {
            for (var part : font.split(note, W - DETAIL_X - 12)) {
                g.text(font, part, x, y, 0xFF707070, false);
                y += 9;
            }
        }
        y += 3;

        g.text(font, Component.translatable("gui.easy_farms.jei.outputs"), x, y, 0xFF404040, false);
        y += 11;
        int col = 0;
        int startX = x;
        for (DropEntry drop : r.drops()) {
            List<ItemStack> stacks = new ArrayList<>();
            List<Float> chances = new ArrayList<>();
            if (drop.lootTable().isPresent()) {
                for (var entry : LootPreviewClient.get(drop.lootTable().get())) {
                    Item item = BuiltInRegistries.ITEM.getValue(entry.item());
                    if (item != Items.AIR) { stacks.add(new ItemStack(item)); chances.add(entry.chance()); }
                }
                for (Identifier preview : drop.preview()) {
                    Item item = BuiltInRegistries.ITEM.getValue(preview);
                    if (item != Items.AIR) { stacks.add(new ItemStack(item)); chances.add(-1f); }
                }
            } else {
                Item item = BuiltInRegistries.ITEM.getValue(drop.item());
                if (item != Items.AIR) { stacks.add(new ItemStack(item, Math.max(1, drop.max()))); chances.add(drop.chance()); }
            }
            for (int i = 0; i < stacks.size(); i++) {
                if (col == 7) { col = 0; y += 20; }
                int sx = startX + col * 20;
                slot(g, sx, y);
                ItemStack stack = stacks.get(i);
                g.item(stack, sx + 1, y + 1);
                List<Component> lines = new ArrayList<>();
                lines.add(stack.getHoverName());
                if (drop.lootTable().isEmpty()) {
                    lines.add(Component.translatable("gui.easy_farms.jei.count", drop.min(), drop.max()).withStyle(ChatFormatting.GRAY));
                    if (drop.chance() < 1F) lines.add(Component.translatable("gui.easy_farms.jei.chance", Math.round(drop.chance() * 1000) / 10.0).withStyle(ChatFormatting.GRAY));
                    drop.fortuneMax().ifPresent(m -> lines.add(Component.translatable("gui.easy_farms.jei.fortune", drop.fortuneMin().orElse(drop.min()), m).withStyle(ChatFormatting.GRAY)));
                    drop.lootingMax().ifPresent(m -> lines.add(Component.translatable("gui.easy_farms.jei.looting", drop.lootingMin().orElse(drop.min()), m).withStyle(ChatFormatting.GRAY)));
                    if (drop.silkOnly()) lines.add(Component.translatable("gui.easy_farms.jei.silk_only").withStyle(ChatFormatting.GRAY));
                    drop.silkItem().ifPresent(id -> lines.add(Component.translatable("gui.easy_farms.jei.silk", new ItemStack(BuiltInRegistries.ITEM.getValue(id)).getHoverName()).withStyle(ChatFormatting.GRAY)));
                    drop.smeltItem().ifPresent(id -> lines.add(Component.translatable("gui.easy_farms.jei.smelter", new ItemStack(BuiltInRegistries.ITEM.getValue(id)).getHoverName()).withStyle(ChatFormatting.GRAY)));
                    drop.fireItem().ifPresent(id -> lines.add(Component.translatable("gui.easy_farms.jei.fire", new ItemStack(BuiltInRegistries.ITEM.getValue(id)).getHoverName()).withStyle(ChatFormatting.GRAY)));
                } else {
                    lines.add(Component.translatable("gui.easy_farms.jei.loot_table", drop.lootTable().get().toString()).withStyle(ChatFormatting.AQUA));
                    if (chances.get(i) >= 0) lines.add(Component.translatable("gui.easy_farms.jei.loot_chance", Math.round(chances.get(i) * 1000) / 10.0).withStyle(ChatFormatting.GRAY));
                }
                hovers.add(new Hover(sx, y, 18, 18, lines));
                col++;
            }
        }
        if (r.fluid().isPresent()) {
            if (col == 7) { col = 0; y += 20; }
            int sx = startX + col * 20;
            slot(g, sx, y);
            g.item(d.icon(), sx + 1, y + 1);
            add(sx, y, 18, 18, FluidTint.name(r.fluid().get().fluid()), Component.translatable("gui.easy_farms.recipes.fluid_amount", r.fluid().get().amount()).withStyle(ChatFormatting.GRAY));
        }
    }

    private static void slot(GuiGraphicsExtractor g, int x, int y) {
        g.fill(x, y, x + 18, y + 18, 0xFF373737);
        g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
