package neko.autotrader;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

import java.util.function.BooleanSupplier;

/** The dark window with the moving line on top that all screens of the mod share. */
abstract class Panel extends Screen {
	static final int ACCENT_2 = 0xFF8A6BFF;
	static final int GRAY = 0xFF8B94A7;
	static final int WHITE = 0xFFFFFFFF;
	static final int GREEN = 0xFF5CFF9D;
	static final int YELLOW = 0xFFFFC857;
	static final int WIDTH = 316;
	static final int HEIGHT = 232;
	static final int PAD = 12;
	static final int INNER = WIDTH - 2 * PAD;

	private final long openedAt = Util.getMillis();
	int left;
	int top;

	Panel(String title) {
		super(Component.literal(title));
	}

	@Override
	protected void init() {
		left = (width - WIDTH) / 2;
		top = Math.max(2, (height - HEIGHT) / 2);
	}

	/** Coordinates of everything inside the panel count from its inner left edge and its top. */
	FlatButton add(int x, int y, int w, int h, String label, Runnable onPress, BooleanSupplier enabled, BooleanSupplier lit) {
		return addRenderableWidget(new FlatButton(left + PAD + x, top + y, w, h, label, onPress, enabled, lit));
	}

	FlatButton add(int x, int y, int w, int h, String label, Runnable onPress) {
		return add(x, y, w, h, label, onPress, () -> true, () -> false);
	}

	/** Adds a text field with a flat frame, which is 4 pixels larger on every side. */
	void addFlat(EditBox box) {
		box.setBordered(false);
		addRenderableOnly((g, mouseX, mouseY, delta) -> {
			g.fill(box.getX() - 4, box.getY() - 4, box.getRight() + 4, box.getBottom() + 2, 0xFF0B0E14);
			g.outline(box.getX() - 4, box.getY() - 4, box.getWidth() + 8, box.getHeight() + 6, box.isFocused() ? FlatButton.ACCENT : 0xFF33405A);
		});
		addRenderableWidget(box);
	}

	abstract void drawContent(GuiGraphicsExtractor g, int mouseX, int mouseY);

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		float open = 1 - (float) Math.pow(1 - Mth.clamp((Util.getMillis() - openedAt) / 180F, 0, 1), 3);
		g.pose().pushMatrix();
		g.pose().translate(0, (1 - open) * 12);
		for (int i = 6; i > 0; i--) { // soft glow
			g.fill(left - i, top - i, left + WIDTH + i, top + HEIGHT + i, ARGB.color((int) (open * 9), FlatButton.ACCENT));
		}
		g.fill(left, top, left + WIDTH, top + HEIGHT, ARGB.color((int) (open * 240), 0x10141C));
		float phase = (Util.getMillis() % 6000) / 6000F;
		for (int x = 0; x < WIDTH; x += 2) { // moving accent line
			float mix = 0.5F + 0.5F * Mth.sin((x / (float) WIDTH + phase) * Mth.TWO_PI);
			g.fill(left + x, top, left + x + 2, top + 2, ARGB.srgbLerp(mix, FlatButton.ACCENT, ACCENT_2));
		}
		text(g, title.getString(), 0, 10, WHITE);
		drawContent(g, mouseX, mouseY);
		super.extractRenderState(g, mouseX, mouseY, delta);
		g.pose().popMatrix();
	}

	void text(GuiGraphicsExtractor g, String text, int x, int y, int color) {
		g.text(font, text, left + PAD + x, top + y, color, false);
	}

	void text(GuiGraphicsExtractor g, String text, int x, int y, int maxWidth, int color) {
		text(g, fit(text, maxWidth), x, y, color);
	}

	void textRight(GuiGraphicsExtractor g, String text, int right, int y, int color) {
		text(g, text, right - font.width(text), y, color);
	}

	String fit(String text, int maxWidth) {
		return font.width(text) <= maxWidth ? text : font.plainSubstrByWidth(text, maxWidth - font.width("...")) + "...";
	}

	@Override
	public void removed() {
		Config.get().save();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}
}
