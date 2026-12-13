package io.github.sotadevop.kingdomquest.client;

import net.minecraft.client.gui.screens.Screen;

/**
 * Where a screen that the server opens leads back to (user, 2026-12-13: every sub-screen goes back one level). A
 * button that asks the server for a screen (the realm, the chronicle) leaves its own screen here; the screen that
 * arrives takes it as its parent. Only for a few seconds: a screen opened later by other means (the map item, a
 * chronicler) is a top-level screen.
 */
public final class Nav {
	private static Screen next;
	private static long at;

	private Nav() {
	}

	/** The screen that asked: the answer goes back to it. */
	public static void expect(Screen parent) {
		next = parent;
		at = System.currentTimeMillis();
	}

	/** The parent for the screen just opened, or null (top level). */
	public static Screen take() {
		Screen s = System.currentTimeMillis() - at < 5000 ? next : null;
		next = null;
		return s;
	}
}
