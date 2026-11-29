package gg.texturepacks.mod.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import gg.texturepacks.mod.gui.PacksSettingsScreen;

/** Mod Menu's "configure" button opens the Packs settings. Loaded only when Mod Menu is present. */
public final class ModMenuEntry implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return PacksSettingsScreen::new;
    }
}
