package net.createteleporters.world.inventory;

import net.createteleporters.block.entity.QuantumDialerBlockEntity;
import net.createteleporters.init.CreateteleportersModMenus;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

import static net.createteleporters.block.entity.QuantumDialerBlockEntity.SLOTS;

public final class QuantumDialerMenu extends AbstractContainerMenu {
    public static final int COLUMN_WIDTH = 102;
    @Nullable private final QuantumDialerBlockEntity dialer;
    private final DataSlot selected = DataSlot.standalone();
    private final DataSlot powered = DataSlot.standalone();
    private final NonNullList<ItemStack> lastShown = NonNullList.withSize(SLOTS, ItemStack.EMPTY);

    public QuantumDialerMenu(int id, Inventory inventory) {
        this(id, inventory, null);
    }

    public QuantumDialerMenu(int id, Inventory inventory, @Nullable QuantumDialerBlockEntity dialer) {
        super(CreateteleportersModMenus.QUANTUM_DIALER.get(), id);
        this.dialer = dialer;
        Container links = dialer == null ? new SimpleContainer(SLOTS) : dialer.linkInventory();
        for (int i = 0; i < SLOTS; i++) {
            addSlot(new Slot(links, i, 7 + i % 3 * COLUMN_WIDTH, 28 + i / 3 * 20) {
                @Override public int getMaxStackSize() { return 1; }
                @Override public boolean mayPlace(ItemStack stack) { return QuantumDialerBlockEntity.isSavedLink(stack); }
            });
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(inventory, 9 + row * 9 + col, 148 + col * 18, 149 + row * 18));
        for (int col = 0; col < 9; col++)
            addSlot(new Slot(inventory, col, 148 + col * 18, 207));
        addDataSlot(selected);
        addDataSlot(powered);
        refresh();
    }

    public int selectedSlot() { return selected.get(); }
    public boolean powered() { return powered.get() != 0; }
    public ItemStack link(int slot) {
        return slot > 0 && slot <= SLOTS ? getSlot(slot - 1).getItem() : ItemStack.EMPTY;
    }

    private void refresh() {
        if (dialer == null || dialer.isRemoved()) return;
        selected.set(dialer.selectedSlot());
        powered.set(dialer.power() == 0 ? 0 : 1);
        // Reject edits if another player replaced the link since this viewer's last sync.
        for (int i = 0; i < SLOTS; i++) {
            ItemStack stack = getSlot(i).getItem();
            if (!ItemStack.matches(stack, lastShown.get(i))) lastShown.set(i, stack.copy());
        }
    }

    @Override
    public void broadcastChanges() {
        refresh();
        super.broadcastChanges();
    }

    @Override
    public boolean stillValid(Player player) {
        if (dialer == null) return player.level().isClientSide;
        return player.isAlive() && player.mayBuild() && !player.isSpectator() && !dialer.isRemoved()
            && player.level() == dialer.getLevel() && player.canInteractWithBlock(dialer.getBlockPos(), 4)
            && player.level().getBlockEntity(dialer.getBlockPos()) == dialer;
    }

    private boolean canEdit(Player player, int slot) {
        return dialer != null && player.containerMenu == this && stillValid(player) && !link(slot).isEmpty()
            && ItemStack.matches(link(slot), lastShown.get(slot - 1));
    }

    public boolean rename(Player player, int slot, int stateId, String name) {
        if (stateId != getStateId() || !canEdit(player, slot) || !dialer.rename(slot, name)) return false;
        broadcastChanges();
        return true;
    }

    @Override
    public boolean clickMenuButton(Player player, int slot) {
        if (!canEdit(player, slot) || !dialer.dial(slot)) return false;
        broadcastChanges();
        return true;
    }

    @Override
    public void clicked(int index, int button, ClickType action, Player player) {
        if (player.containerMenu == this && stillValid(player)) super.clicked(index, button, action, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size() || player.containerMenu != this || !stillValid(player)) return ItemStack.EMPTY;
        Slot source = getSlot(index);
        ItemStack stack = source.getItem();
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack original = stack.copy();
        if (index < SLOTS) {
            if (!moveItemStackTo(stack, SLOTS, slots.size(), true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, 0, SLOTS, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) source.setByPlayer(ItemStack.EMPTY);
        else source.setChanged();
        source.onTake(player, stack);
        return original;
    }
}
