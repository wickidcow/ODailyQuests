package com.ordwen.odailyquests.quests.types.custom.crate;

import com.ordwen.odailyquests.events.listeners.crate.CrateQuestProgressEvent;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.quests.types.shared.BasicQuest;
import com.ordwen.odailyquests.tools.PluginLogger;
import com.ordwen.odailyquests.tools.PluginUtils;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.Event;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Quest completed by opening crates from ExcellentCrates.
 *
 * <p>The integration is intentionally reflection-based so ODailyQuests can build even when
 * ExcellentCrates does not publish its API artifact to a public Maven repository.</p>
 */
public class CrateOpenQuest extends AbstractQuest {

    private static final String REQUIRED = "required";
    private final Set<String> expectedCrate = new HashSet<>();

    public CrateOpenQuest(BasicQuest base) {
        super(base);
    }

    @Override
    public String getType() {
        return "CRATE_OPEN";
    }

    @Override
    public boolean canProgress(@Nullable Event provided, Progression progression) {
        return provided instanceof CrateQuestProgressEvent event && event.matches(expectedCrate);
    }

    @Override
    public boolean loadParameters(ConfigurationSection section, String file, String index) {
        expectedCrate.clear();

        if (!PluginUtils.isPluginEnabled("ExcellentCrates")) {
            PluginLogger.configurationError(file, index, null, "You must have ExcellentCrates installed to use this quest.");
            return false;
        }

        if (section.isList(REQUIRED)) {
            for (String crate : section.getStringList(REQUIRED)) {
                if (crate != null && !crate.isBlank()) {
                    expectedCrate.add(crate.trim().toLowerCase(Locale.ROOT));
                }
            }
        } else if (section.isString(REQUIRED)) {
            final String crate = section.getString(REQUIRED);
            if (crate != null && !crate.isBlank()) {
                expectedCrate.add(crate.trim().toLowerCase(Locale.ROOT));
            }
        }

        return true;
    }
}
