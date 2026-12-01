package org.dawnoftime.onceuponatown;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

// The single way the mod counts, gives and takes items of a player inventory.
public final class PlayerItems {

    private PlayerItems() {}

    // Server side. Gives one legal stack at a time, what does not fit is dropped on the ground.
    // The given stack is consumed.
    public static void give(Player player, ItemStack stack) {
        while (!stack.isEmpty()) {
            player.getInventory().placeItemBackInInventory(stack.split(stack.getMaxStackSize()));
        }
    }

    public static void give(Player player, Item item, int amount) {
        give(player, new ItemStack(item, amount));
    }

    public static int count(Player player, Item item) {
        Inventory inventory = player.getInventory();
        int count = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    // Server side. Removes up to amount items, callers check count() first.
    public static void take(Player player, Item item, int amount) {
        Inventory inventory = player.getInventory();
        int remaining = amount;
        for (int i = 0; i < inventory.getContainerSize() && remaining > 0; i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.is(item)) continue;
            int taken = Math.min(remaining, stack.getCount());
            stack.shrink(taken);
            remaining -= taken;
            if (stack.isEmpty()) inventory.setItem(i, ItemStack.EMPTY);
        }
    }
}
