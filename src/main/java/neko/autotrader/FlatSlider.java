package neko.autotrader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

import java.util.function.DoubleConsumer;
import java.util.function.Supplier;

/** Vanilla slider behaviour with the look of {@link FlatButton}. */
final class FlatSlider extends AbstractSliderButton {
	private final DoubleConsumer apply;
	private final Supplier<String> label;

	FlatSlider(int x, int y, int width, int height, double value, DoubleConsumer apply, Supplier<String> label) {
		super(x, y, width, height, Component.literal(label.get()), value);
		this.apply = apply;
		this.label = label;
	}

	@Override
	protected void updateMessage() {
		setMessage(Component.literal(label.get()));
	}

	@Override
	protected void applyValue() {
		apply.accept(value);
	}

	@Override
	public void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		g.fill(getX(), getY(), getRight(), getBottom(), 0xFF1D2432);
		int end = getX() + (int) (value * (getWidth() - 4));
		g.fill(getX(), getY(), end, getBottom(), 0xFF22384F);
		g.outline(getX(), getY(), getWidth(), getHeight(), isHoveredOrFocused() ? FlatButton.ACCENT : 0xFF33405A);
		g.fill(end, getY(), end + 4, getBottom(), FlatButton.ACCENT);
		g.centeredText(Minecraft.getInstance().font, getMessage(), getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, 0xFFFFFFFF);
	}
}
