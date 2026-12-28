package dev.claudecraft;

import com.terraformersmc.modmenu.api.*;

public class Menu implements ModMenuApi {
  @Override public ConfigScreenFactory<?> getModConfigScreenFactory() { return SettingsScreen::new; }
}
