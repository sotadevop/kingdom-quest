package io.github.sotadevop.kingdomquest.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A small window with one full-width button per row and Done at the bottom right (the steward's window, the
 * architect's maintenance). Done goes back to the screen it came from, or closes it when there is none
 * (user, 2026-12-13: vanilla Done everywhere, a sub-screen goes back one level).
 */
abstract class RowsScreen extends Screen {
	private static final int W = 220;
	private static final int ROW = 22;

	/** One button: its label (red: can't be undone, see {@link Ui#red}), what it does, whether it can be pressed now. */
	protected record Row(Component label, Runnable run, boolean active, Component hint) {
	}

	protected final Screen parent;
	private final List<Button> buttons = new ArrayList<>();
	private int left;
	private int top;
	private int h;

	protected RowsScreen(Component title, Screen parent) {
		super(title);
		this.parent = parent;
	}

	protected abstract List<Row> rows();

	@Override
	protected void init() {
		this.buttons.clear();
		List<Row> rows = rows();
		this.h = 30 + rows.size() * ROW + 30;
		this.left = (this.width - W) / 2;
		this.top = (this.height - this.h) / 2;
		for (int i = 0; i < rows.size(); i++) {
			Row r = rows.get(i);
			Button.Builder bb = Button.builder(r.label(), b -> r.run().run()).bounds(this.left + 8, this.top + 26 + i * ROW, W - 16, 18);
			if (r.hint() != null) {
				bb.tooltip(Tooltip.create(r.hint()));
			}
			Button b = bb.build();
			b.active = r.active();
			this.buttons.add(this.addRenderableWidget(b));
		}
		this.buttons.add(this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> this.onClose())
				.bounds(this.left + W - 8 - 70, this.top + this.h - 24, 70, 18).build()));
	}

	@Override
	public void onClose() {
		if (this.parent != null && this.minecraft != null) {
			this.minecraft.setScreenAndShow(this.parent);
		} else {
			super.onClose();
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractBackground(g, mouseX, mouseY, partialTick);
		Ui.panel(g, this.left, this.top, W, this.h, ClientConfig.colors());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(g, mouseX, mouseY, partialTick);
		Theme t = ClientConfig.colors();
		for (Button b : this.buttons) {
			Ui.modernButton(g, this.font, b, t);
		}
		g.text(this.font, this.title, this.left + 8, this.top + 9, t.heading(), false);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
