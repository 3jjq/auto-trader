package neko.autotrader;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The crafting recipes in the player's recipe book, the only ones a server tells the client about. */
final class Recipes {
	/** The entry's own id changes with every login, so saved recipes are found again by {@code key}. */
	record Known(RecipeDisplayEntry entry, ItemStack result, String key, boolean small, List<Ingredient> needs) {
		Setup.Craft toCraft() {
			Setup.Craft craft = new Setup.Craft();
			craft.recipe = key;
			craft.item = Items.id(result.getItem());
			craft.small = small;
			craft.from = needs.stream().map(Recipes::firstItem).toList();
			return craft;
		}

		boolean uses(Item item) {
			return needs.stream().anyMatch(need -> need.items().anyMatch(holder -> holder.value() == item));
		}
	}

	private Recipes() {
	}

	static Map<String, Known> known(Minecraft mc) {
		ContextMap context = SlotDisplayContext.fromLevel(mc.level);
		Map<String, Known> known = new LinkedHashMap<>();
		mc.player.getRecipeBook().getCollections().forEach(collection -> collection.getRecipes().forEach(entry -> {
			boolean small;
			if (entry.display() instanceof ShapedCraftingRecipeDisplay shaped) {
				small = shaped.width() <= 2 && shaped.height() <= 2;
			} else if (entry.display() instanceof ShapelessCraftingRecipeDisplay shapeless) {
				small = shapeless.ingredients().size() <= 4;
			} else {
				return;
			}
			List<Ingredient> needs = entry.craftingRequirements().orElse(List.of());
			ItemStack result = entry.display().result().resolveForFirstStack(context);
			if (!needs.isEmpty() && !result.isEmpty()) {
				String key = result.getCount() + " " + Items.id(result.getItem()) + " from "
						+ needs.stream().map(Recipes::firstItem).sorted().collect(Collectors.joining(" "));
				known.put(key, new Known(entry, result, key, small, needs));
			}
		}));
		return known;
	}

	private static String firstItem(Ingredient ingredient) {
		return ingredient.items().map(holder -> Items.id(holder.value())).min(String::compareTo).orElse("minecraft:air");
	}

	/** How often the recipe can be crafted from the inventory and the grid while {@code keep} of every ingredient stay. */
	static int craftable(AbstractCraftingMenu menu, Known recipe, int keep) {
		Map<Item, Integer> have = new HashMap<>();
		for (Slot slot : menu.slots) {
			// The server refuses to craft with damaged, enchanted or renamed items as well.
			if ((Items.isMainSlot(slot) || menu.getInputGridSlots().contains(slot)) && isPlain(slot.getItem())) {
				have.merge(slot.getItem().getItem(), slot.getItem().getCount(), Integer::sum);
			}
		}
		StackedContents<Holder<Item>> contents = new StackedContents<>();
		have.forEach((item, count) -> {
			if (count > keep) {
				contents.account(BuiltInRegistries.ITEM.wrapAsHolder(item), count - keep);
			}
		});
		return contents.tryPickAll(recipe.needs(), Integer.MAX_VALUE, null);
	}

	private static boolean isPlain(ItemStack stack) {
		return !stack.isEmpty() && Inventory.isUsableForCrafting(stack);
	}
}
