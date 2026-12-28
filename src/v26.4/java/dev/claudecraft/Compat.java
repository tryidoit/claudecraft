package dev.claudecraft;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.KeyEvent;

/** Calls that differ between game versions. */
final class Compat {
  static boolean visible(AbstractWidget w) { return w.isVisible(); }
  static KeyEvent enterKey() { return new KeyEvent(40, 13, 0, false); }
}
