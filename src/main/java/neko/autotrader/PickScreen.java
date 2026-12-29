package neko.autotrader;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** A searchable grid of items or recipes. Clicking one adds it, clicking it again takes it back. */
final class PickScreen extends Panel {
	/** @param from ingredients shown in the tooltip, empty for plain items */
	record Entry(ItemStack stack, List<String> from, BooleanSupplier chosen, Runnable toggle) {
	}

	private static final int CELL = 20;
	private static final int COLUMNS = INNER / CELL;
	private static final int ROWS = 7;
	private static final int GRID_X = (INNER - COLUMNS * CELL) / 2;
	private static final int GRID_Y = 52;

	private final List<Entry> all;
	private final String empty;
	private List<Entry> shown;
	private int scroll;
	private EditBox search;

	/** @param empty said when there is nothing to pick from */
	PickScreen(String title, List<Entry> all, String empty) {
		super(title);
		this.all = all;
		this.empty = empty;
		shown = all;
	}

	/** Every item in the game, with the ones the player carries first. */
	static List<Item> items(Player player) {
		Set<Item> items = new LinkedHashSet<>();
		player.getInventory().getNonEquipmentItems().forEach(stack -> items.add(stack.getItem()));
		BuiltInRegistries.ITEM.forEach(items::add);
		items.remove(net.minecraft.world.item.Items.AIR);
		return new ArrayList<>(items);
	}

	@Override
	protected void init() {
		super.init();
		String before = search == null ? "" : search.getValue();
		search = new EditBox(font, left + PAD + 4, top + 31, INNER - 8, 10, Component.literal("Search"));
		search.setHint(Component.literal("Search..."));
		search.setValue(before);
		search.setResponder(this::filter);
		addFlat(search);
		setInitialFocus(search);
		add(INNER - 70, 204, 70, 18, "Done", this::onClose);
	}

	private void filter(String text) {
		String wanted = text.toLowerCase(Locale.ROOT).trim();
		shown = all.stream().filter(e -> e.stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(wanted)).toList();
		scroll = 0;
	}

	private int maxScroll() {
		return Math.max(0, (shown.size() + COLUMNS - 1) / COLUMNS - ROWS);
	}

	private Entry at(double mouseX, double mouseY) {
		int x = (int) Math.floor((mouseX - left - PAD - GRID_X) / CELL);
		int y = (int) Math.floor((mouseY - top - GRID_Y) / CELL);
		int index = (scroll + y) * COLUMNS + x;
		return x >= 0 && x < COLUMNS && y >= 0 && y < ROWS && index < shown.size() ? shown.get(index) : null;
	}

	@Override
	void drawContent(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		Entry hovered = at(mouseX, mouseY);
		for (int i = 0; i < ROWS * COLUMNS && scroll * COLUMNS + i < shown.size(); i++) {
			Entry entry = shown.get(scroll * COLUMNS + i);
			int x = left + PAD + GRID_X + i % COLUMNS * CELL;
			int y = top + GRID_Y + i / COLUMNS * CELL;
			boolean chosen = entry.chosen.getAsBoolean();
			g.fill(x, y, x + CELL - 2, y + CELL - 2, chosen ? 0xFF1F4A3A : entry == hovered ? 0xFF27405A : 0xFF1A202C);
			if (chosen || entry == hovered) {
				g.outline(x, y, CELL - 2, CELL - 2, chosen ? GREEN : FlatButton.ACCENT);
			}
			g.item(entry.stack, x + 1, y + 1);
			g.itemDecorations(font, entry.stack, x + 1, y + 1);
		}
		if (maxScroll() > 0) {
			int height = ROWS * CELL - 2;
			int bar = Math.max(10, height * ROWS / (maxScroll() + ROWS));
			int y = top + GRID_Y + (height - bar) * scroll / maxScroll();
			g.fill(left + WIDTH - 7, y, left + WIDTH - 5, y + bar, FlatButton.ACCENT);
		}
		if (shown.isEmpty()) {
			g.textWithWordWrap(font, Component.literal(all.isEmpty() ? empty : "Nothing found."), left + PAD, top + GRID_Y + 6, INNER, GRAY, false);
		}
		long chosen = all.stream().filter(e -> e.chosen.getAsBoolean()).count();
		text(g, "Click to add or remove.  " + chosen + " selected", 0, 209, GRAY);
		if (hovered != null) {
			List<Component> lines = new ArrayList<>(List.of(hovered.stack.getHoverName()));
			counted(hovered.from).forEach(line -> lines.add(Component.literal(line).withColor(GRAY)));
			g.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
		}
	}

	/** Turns nine times the same item into "9 x Emerald". */
	static List<String> counted(Collection<String> ids) {
		return ids.stream().distinct().map(id -> ids.stream().filter(id::equals).count() + " x " + Items.name(id)).toList();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
		Entry entry = at(event.x(), event.y());
		if (entry != null) {
			entry.toggle.run();
			AbstractWidget.playButtonClickSound(minecraft.getSoundManager());
			return true;
		}
		return super.mouseClicked(event, doubled);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double sideways, double amount) {
		scroll = Math.clamp(scroll - (int) Math.signum(amount), 0, maxScroll());
		return true;
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(new MenuScreen());
	}
}
