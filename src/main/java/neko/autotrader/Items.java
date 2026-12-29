package neko.autotrader;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Item names, ids and counting. The mod tells items apart by kind only, not by name or enchantment. */
final class Items {
	private Items() {
	}

	static String id(Item item) {
		return BuiltInRegistries.ITEM.getKey(item).toString();
	}

	static Item get(String id) {
		return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
	}

	static boolean exists(String id) {
		Identifier parsed = id == null ? null : Identifier.tryParse(id);
		return parsed != null && BuiltInRegistries.ITEM.containsKey(parsed);
	}

	static String name(String id) {
		return get(id).getDefaultInstance().getHoverName().getString();
	}

	/** The name, or for enchanted books what is on them. */
	static String describe(ItemStack stack) {
		ItemEnchantments stored = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
		return stored.isEmpty() ? stack.getHoverName().getString() : stored.entrySet().stream()
				.map(e -> Enchantment.getFullname(e.getKey(), e.getIntValue()).getString()).collect(Collectors.joining(", "));
	}

	static <T> List<T> clean(List<T> list, Predicate<T> valid) {
		List<T> result = new ArrayList<>();
		if (list != null) {
			list.stream().filter(entry -> entry != null && valid.test(entry)).forEach(result::add);
		}
		return result;
	}

	static int count(Player player, String id) {
		return count(player.getInventory().getNonEquipmentItems(), id);
	}

	static int count(List<ItemStack> stacks, String id) {
		Item item = get(id);
		int count = 0;
		for (ItemStack stack : stacks) {
			count += stack.is(item) ? stack.getCount() : 0;
		}
		return count;
	}

	/** The inventory without the hotbar. The mod never puts anything into the hotbar. */
	static List<ItemStack> storage(Player player) {
		return player.getInventory().getNonEquipmentItems().subList(Inventory.getSelectionSize(), Inventory.INVENTORY_SIZE);
	}

	/** Shift-clicking a result fills the hotbar first. True if this amount would still not end up there. */
	static boolean quickMoveSparesHotbar(Player player, ItemStack result, int amount) {
		boolean empty = false;
		for (ItemStack stack : player.getInventory().getNonEquipmentItems().subList(0, Inventory.getSelectionSize())) {
			if (ItemStack.isSameItemSameComponents(stack, result) && stack.getCount() < stack.getMaxStackSize()) {
				return false;
			}
			empty |= stack.isEmpty();
		}
		return !empty || amount <= room(player, result, Inventory.INVENTORY_SIZE);
	}

	/** How many more of this item fit into the inventory, without the hotbar, while {@code spare} slots stay empty. */
	static int room(Player player, ItemStack wanted, int spare) {
		int partial = 0;
		int empty = 0;
		for (ItemStack stack : storage(player)) {
			if (stack.isEmpty()) {
				empty++;
			} else if (ItemStack.isSameItemSameComponents(stack, wanted)) {
				partial += stack.getMaxStackSize() - stack.getCount();
			}
		}
		return partial + Math.max(0, empty - spare) * wanted.getMaxStackSize();
	}

	static boolean isMainSlot(Slot slot) {
		return slot.container instanceof Inventory && slot.getContainerSlot() < Inventory.INVENTORY_SIZE;
	}

	static boolean isStorageSlot(Slot slot) {
		return isMainSlot(slot) && slot.getContainerSlot() >= Inventory.getSelectionSize();
	}

}
