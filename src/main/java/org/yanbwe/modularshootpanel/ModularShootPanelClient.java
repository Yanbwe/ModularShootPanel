package org.yanbwe.modularshootpanel;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.yanbwe.modularshootpanel.client.PanelConfig;

/**
 * Client entry point for ModularShoot: Panel — registers the client-side
 * configuration screen and the {@link PanelConfig} spec.
 *
 * <p>This class is {@code @Mod(dist = Dist.CLIENT)} and therefore only loads
 * on the client; it will never be loaded on dedicated servers, so accessing
 * client-side code from here is safe.</p>
 *
 * <p>The config is editable from {@code Options → Mods → ModularShoot: Panel}.</p>
 */
@Mod(value = ModularShootPanel.MODID, dist = Dist.CLIENT)
public class ModularShootPanelClient {
    public ModularShootPanelClient(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        // First client config: shoot panel display settings.
        // Editable from Options → Mods → ModularShoot: Panel.
        container.registerConfig(ModConfig.Type.CLIENT, PanelConfig.SPEC);
    }
}
