package net.createteleporters.client.gui;

import net.createteleporters.block.entity.QuantumDialerBlockEntity;
import net.createteleporters.init.CreateteleportersModItems;
import net.createteleporters.network.RenameDestination;
import net.createteleporters.world.inventory.QuantumDialerMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.time.Duration;

public final class QuantumDialerScreen extends AbstractContainerScreen<QuantumDialerMenu> {
    private static final String KEY = "gui.createteleporters.quantum_dialer.";
    private static final int KEY_WIDTH = QuantumDialerMenu.COLUMN_WIDTH - 22;
    private static final int INK = 0xff211c25, VIOLET = 0xffdf99fb, BRASS = 0xffffd786;
    private final ItemStack icon = CreateteleportersModItems.QUANTUM_DIALER.get().getDefaultInstance();
    private final Button[] keys = new Button[QuantumDialerBlockEntity.SLOTS];
    private final Entry[] entries = new Entry[keys.length];
    private int editing;
    private EditBox name;
    private Button save, dial;

    public QuantumDialerScreen(QuantumDialerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 316;
        imageHeight = 231;
    }

    private record Entry(ItemStack stack, String name, String dimension, String coordinates) {
        static Entry read(ItemStack stack) {
            if (stack.isEmpty()) return new Entry(stack, "", "", "");
            var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            return new Entry(stack, stack.getOrDefault(DataComponents.CUSTOM_NAME, Component.empty()).getString(),
                data.getString("dimension"), QuantumDialerBlockEntity.target(data).toShortString());
        }

        String label() { return name.isBlank() ? coordinates : name; }
    }

    @Override
    protected void init() {
        super.init();
        String draft = name == null ? "" : name.getValue();
        for (int i = 0; i < keys.length; i++) {
            int slot = i + 1;
            Slot item = menu.getSlot(i);
            keys[i] = addRenderableWidget(new DialButton(item.x + 19, item.y - 1, KEY_WIDTH,
                Component.empty(), b -> edit(slot), slot));
            keys[i].setTooltipDelay(Duration.ofMillis(350));
        }
        name = addRenderableWidget(new EditBox(font, leftPos + 8, topPos + 181, 124, 18, Component.translatable(KEY + "name")));
        name.setMaxLength(QuantumDialerBlockEntity.MAX_NAME_LENGTH);
        name.setHint(Component.translatable(KEY + "name"));
        name.setValue(draft);
        save = addRenderableWidget(new DialButton(8, 205, 40, Component.translatable(KEY + "save"), b -> saveName(), 0));
        dial = addRenderableWidget(new DialButton(50, 205, 40, Component.translatable(KEY + "dial"), b ->
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, editing), 0));
        addRenderableWidget(new DialButton(92, 205, 40, CommonComponents.GUI_DONE, b -> onClose(), 0));
        name.setResponder(value -> updateButtons());
        refresh(true);
    }

    private void edit(int slot) {
        editing = slot;
        name.setValue(slot == 0 ? "" : entries[slot - 1].name());
        name.moveCursorToStart(false);
        updateButtons();
    }

    private void saveName() {
        if (!save.active) return;
        PacketDistributor.sendToServer(new RenameDestination(menu.containerId, menu.getStateId(), editing, name.getValue()));
        setFocused(null);
    }

    private void updateButtons() {
        name.active = editing != 0;
        name.setEditable(name.active);
        save.active = editing != 0 && !name.getValue().strip().equals(entries[editing - 1].name());
        dial.active = editing != 0 && !menu.powered() && menu.selectedSlot() != editing;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refresh(false);
    }

    @Override
    protected void slotClicked(Slot slot, int index, int button, ClickType action) {
        ItemStack previous = slot == null ? ItemStack.EMPTY : slot.getItem();
        super.slotClicked(slot, index, button, action);
        refresh(false);
        if (slot != null && slot.index < keys.length && slot.hasItem() && previous != slot.getItem())
            edit(slot.index + 1);
    }

    private void refresh(boolean init) {
        int first = 0;
        boolean changed = false;
        for (int i = 0; i < entries.length; i++) {
            ItemStack stack = menu.link(i + 1);
            keys[i].active = !stack.isEmpty();
            if (!stack.isEmpty() && first == 0) first = i + 1;
            boolean replaced = entries[i] == null || stack != entries[i].stack();
            if (!replaced && !init) continue;
            var entry = Entry.read(stack);
            entries[i] = entry;
            changed |= replaced && editing == i + 1;
            keys[i].setMessage(Component.literal(entry.label()));
            keys[i].setTooltip(stack.isEmpty() ? null : Tooltip.create(Component.literal(
                (entry.name().isEmpty() ? "" : entry.name() + "\n") + entry.dimension() + "\n" + entry.coordinates())));
        }
        if (editing == 0 || menu.link(editing).isEmpty()) {
            int slot = menu.link(menu.selectedSlot()).isEmpty() ? first : menu.selectedSlot();
            if (editing != slot) edit(slot);
        } else if (changed) {
            edit(editing);
        }
        updateButtons();
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (name.canConsumeInput() && key != GLFW.GLFW_KEY_ESCAPE && key != GLFW.GLFW_KEY_TAB) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) saveName();
            else name.keyPressed(key, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private String fit(String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, width - font.width("…")) + "…";
    }

    private static void bevel(GuiGraphics g, int x, int y, int w, int h, int light, int fill, int dark) {
        g.fill(x, y, x + w, y + h, INK);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, dark);
        g.fill(x + 1, y + 1, x + w - 2, y + h - 2, light);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, fill);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        if (hoveredSlot != null && hoveredSlot.index < keys.length && !hoveredSlot.hasItem() && menu.getCarried().isEmpty())
            g.renderTooltip(font, Component.translatable(KEY + "link"), mx, my);
        else renderTooltip(g, mx, my);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(leftPos, topPos, 0);
        bevel(g, 0, 0, imageWidth, imageHeight, 0xff837887, 0xff403946, 0xff2a242c);
        bevel(g, 0, 0, imageWidth, 22, 0xfff3c5ff, 0xffc679e1, 0xff884496);
        g.renderItem(icon, 7, 3);
        g.drawString(font, title, 28, 7, INK, false);
        int active = menu.selectedSlot();
        boolean online = !menu.link(active).isEmpty();
        int signal = menu.powered() ? 0xffff6857 : online ? 0xff77ee80 : 0xff89838b;
        Component status = active == 0 ? Component.translatable(KEY + "idle") :
            Component.translatable(KEY + (menu.powered() ? "powered" : "active"), active,
                online ? entries[active - 1].label() : Component.translatable(KEY + "closed"));
        String label = fit(status.getString(), imageWidth - 56 - font.width(title));
        int statusX = imageWidth - 8 - font.width(label);
        g.fill(statusX - 12, 7, statusX - 5, 14, INK);
        g.fill(statusX - 11, 8, statusX - 6, 13, signal);
        g.drawString(font, label, statusX, 7, INK, false);

        g.fill(2, 130, 140, 131, INK);
        if (editing == 0) {
            g.drawWordWrap(font, Component.translatable(KEY + "empty"), 9, 140, 121, BRASS);
        } else {
            var entry = entries[editing - 1];
            g.drawString(font, Component.translatable(KEY + "slot", editing), 8, 137, BRASS, false);
            bevel(g, 8, 149, 124, 26, 0xff161119, 0xff29232f, 0xff625769);
            g.drawString(font, fit(entry.dimension(), 114), 13, 153, VIOLET, false);
            g.drawString(font, fit(entry.coordinates(), 114), 13, 164, 0xfff7f3fe, false);
        }

        bevel(g, 140, 130, 176, 101, 0xfff7f4eb, 0xffc9c5c3, 0xff817d80);
        g.drawString(font, playerInventoryTitle, 148, 137, INK, false);
        int count = 0;
        for (var key : keys) if (key.active) count++;
        String amount = count + " / " + keys.length;
        g.drawString(font, amount, imageWidth - 8 - font.width(amount), 137, INK, false);
        for (Slot slot : menu.slots) {
            int x = slot.x - 1, y = slot.y - 1;
            if (slot.index < keys.length) {
                g.fill(x, y, x + 18, y + 18, 0xff241e29);
                g.renderOutline(x, y, 18, 18, slot.index + 1 == active ? signal : 0xff837887);
            } else {
                g.fill(x, y, x + 18, y + 18, 0xfff9f7f5);
                g.fill(x, y, x + 17, y + 17, 0xff524b55);
                g.fill(x + 1, y + 1, x + 17, y + 17, 0xff8e888f);
            }
        }
        g.pose().popPose();
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {}

    private final class DialButton extends Button {
        private final int slot;
        DialButton(int x, int y, int width, Component message, OnPress press, int slot) {
            super(leftPos + x, topPos + y, width, 18, message, press, DEFAULT_NARRATION);
            this.slot = slot;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            int x = getX(), y = getY();
            boolean hover = active && isHoveredOrFocused();
            if (slot == 0) {
                if (hover) bevel(g, x, y, width, height, 0xffffebbd, 0xffefbc65, 0xff995a2b);
                else if (active) bevel(g, x, y, width, height, 0xffefefef, 0xffbbb8b8, 0xff66606b);
                else bevel(g, x, y, width, height, 0xff78717e, 0xff615a68, 0xff39333f);
                String label = fit(getMessage().getString(), width - 6);
                g.drawString(font, label, x + (width - font.width(label)) / 2, y + 5, active ? INK : 0xffaea7b4, false);
                return;
            }
            boolean chosen = slot == editing;
            if (chosen) bevel(g, x, y, width, height, VIOLET, 0xff704186, 0xff482153);
            else if (active) bevel(g, x, y, width, height, 0xff908993, 0xff645d68, 0xff463d48);
            else bevel(g, x, y, width, height, 0xff29232e, 0xff332d38, 0xff544d59);
            if (hover) g.renderOutline(x, y, width, height, BRASS);
            String number = Integer.toString(slot);
            g.drawString(font, number, x + 4, y + 5, active ? BRASS : 0xff968b9d, false);
            if (active) {
                int offset = 7 + font.width(number);
                g.drawString(font, fit(getMessage().getString(), width - offset - 3), x + offset, y + 5, 0xffffffff, false);
            }
        }
    }
}
