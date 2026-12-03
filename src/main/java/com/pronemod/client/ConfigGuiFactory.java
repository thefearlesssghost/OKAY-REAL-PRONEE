package com.pronemod.client;

import com.pronemod.ProneConfig;
import com.pronemod.ProneMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraftforge.common.config.ConfigElement;
import net.minecraftforge.fml.client.IModGuiFactory;
import net.minecraftforge.fml.client.config.GuiConfig;
import net.minecraftforge.fml.client.config.IConfigElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The Config button in the Mods list: the three sections of pronemod.cfg. */
public class ConfigGuiFactory implements IModGuiFactory {
    @Override
    public void initialize(Minecraft mc) {
    }

    @Override
    public Class<? extends GuiScreen> mainConfigGuiClass() {
        return ConfigScreen.class;
    }

    @Override
    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return null;
    }

    @Override
    public RuntimeOptionGuiHandler getHandlerFor(RuntimeOptionCategoryElement element) {
        return null;
    }

    public static class ConfigScreen extends GuiConfig {
        public ConfigScreen(GuiScreen parent) {
            super(parent, elements(), ProneMod.MODID, false, false, I18n.format("pronemod.config.title"));
        }

        private static List<IConfigElement> elements() {
            List<IConfigElement> list = new ArrayList<IConfigElement>();
            for (String category : new String[]{ProneConfig.GENERAL, ProneConfig.FOOD, ProneConfig.CAMPFIRE,
                    ProneConfig.VILLAGERS}) {
                ProneConfig.config.setCategoryLanguageKey(category, "pronemod.config.category." + category);
                list.add(new ConfigElement(ProneConfig.config.getCategory(category)));
            }
            return list;
        }
    }
}
