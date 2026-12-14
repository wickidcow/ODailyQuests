package com.ordwen.odailyquests.quests.player;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.api.events.AllCategoryQuestsCompletedEvent;
import com.ordwen.odailyquests.api.events.AllQuestsCompletedEvent;
import com.ordwen.odailyquests.api.events.CategoryTotalRewardReachedEvent;
import com.ordwen.odailyquests.api.events.TotalRewardReachedEvent;
import com.ordwen.odailyquests.configuration.essentials.Debugger;
import com.ordwen.odailyquests.configuration.essentials.RerollMaximum;
import com.ordwen.odailyquests.configuration.essentials.RerollNotAchieved;
import com.ordwen.odailyquests.configuration.functionalities.rewards.TotalRewards;
import com.ordwen.odailyquests.enums.QuestsMessages;
import com.ordwen.odailyquests.quests.categories.CategoriesLoader;
import com.ordwen.odailyquests.quests.categories.Category;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.tools.PluginLogger;
import org.bukkit.entity.Player;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Player quest assignment and completion counters. */
public class PlayerQuests {

    public enum ReplaceResult {
        SUCCESS,
        INVALID_INDEX,
        ALREADY_PRESENT
    }

    private final Long timestamp;
    private int achievedQuests;
    private int totalAchievedQuests;
    private int recentRerolls;
    private final Map<AbstractQuest, Progression> quests;
    private final Map<String, Integer> achievedQuestsByCategory = new HashMap<>();
    private final Map<String, Integer> totalAchievedQuestsByCategory = new HashMap<>();

    public PlayerQuests(Long timestamp, Map<AbstractQuest, Progression> quests) {
        this.timestamp = timestamp;
        this.quests = quests;
        recalculateCurrentAchievements();
    }

    private void recalculateCurrentAchievements() {
        achievedQuests = 0;
        achievedQuestsByCategory.clear();
        for (Map.Entry<AbstractQuest, Progression> entry : quests.entrySet()) {
            if (!entry.getValue().isAchieved()) continue;
            achievedQuests++;
            achievedQuestsByCategory.merge(entry.getKey().getCategoryName(), 1, Integer::sum);
        }
    }

    public Long getTimestamp() {
        return timestamp;
    }

    public void increaseCategoryAchievedQuests(String category, Player player) {
        increaseCategoryAchievedQuests(category, player, true);
    }

    public synchronized void increaseCategoryAchievedQuests(
            String category,
            Player player,
            boolean allowCompletionEvents
    ) {
        Debugger.write("PlayerQuests: recording completion for " + player.getName() + " in " + category + ".");

        achievedQuests++;
        totalAchievedQuests++;
        achievedQuestsByCategory.merge(category, 1, Integer::sum);
        totalAchievedQuestsByCategory.merge(category, 1, Integer::sum);

        if (allowCompletionEvents) {
            if (achievedQuestsByCategory.getOrDefault(category, 0) == countQuestsInCategory(category)) {
                ODailyQuests.INSTANCE.getServer().getPluginManager()
                        .callEvent(new AllCategoryQuestsCompletedEvent(player, category));
            }
            if (achievedQuests == quests.size()) {
                ODailyQuests.INSTANCE.getServer().getPluginManager()
                        .callEvent(new AllQuestsCompletedEvent(player));
            }
        }

        if (TotalRewards.isGlobalStep(totalAchievedQuests)) {
            ODailyQuests.INSTANCE.getServer().getPluginManager()
                    .callEvent(new TotalRewardReachedEvent(player, totalAchievedQuests));
        }
        if (TotalRewards.isCategoryStep(category, totalAchievedQuestsByCategory.get(category))) {
            ODailyQuests.INSTANCE.getServer().getPluginManager().callEvent(
                    new CategoryTotalRewardReachedEvent(player, category, totalAchievedQuestsByCategory.get(category))
            );
        }
    }

    /**
     * The reroll plan is selected before a Vault withdrawal. An unavailable
     * quest replacement must not charge a player and attempt a risky refund.
     *
     * A snapshot of the ordered assignment prevents a synchronous economy
     * callback, new quest period, chain or separate reroll from redirecting
     * the paid action to a different set of quests.
     */
    public static final class PreparedReroll {
        private final PlayerQuests owner;
        private final List<Map.Entry<AbstractQuest, Progression>> before;
        private final LinkedHashMap<AbstractQuest, Progression> after;
        private final AbstractQuest replacedQuest;
        private final boolean all;

        private PreparedReroll(PlayerQuests owner,
                               List<Map.Entry<AbstractQuest, Progression>> before,
                               LinkedHashMap<AbstractQuest, Progression> after,
                               AbstractQuest replacedQuest, boolean all) {
            this.owner = owner;
            this.before = List.copyOf(before);
            this.after = new LinkedHashMap<>(after);
            this.replacedQuest = replacedQuest;
            this.all = all;
        }
    }

    /** Immutable entry references: normal progress can change without changing assignment. */
    static List<Map.Entry<AbstractQuest, Progression>> snapshotAssignments(
            Map<AbstractQuest, Progression> assignments) {
        if (assignments == null || assignments.isEmpty()) return List.of();
        final List<Map.Entry<AbstractQuest, Progression>> snapshot = new ArrayList<>();
        assignments.forEach((quest, progression) ->
                snapshot.add(new AbstractMap.SimpleImmutableEntry<>(quest, progression)));
        return List.copyOf(snapshot);
    }

    static boolean assignmentsMatch(Map<AbstractQuest, Progression> current,
                                    List<Map.Entry<AbstractQuest, Progression>> before) {
        if (current == null || before == null || current.size() != before.size()) return false;
        final var iterator = current.entrySet().iterator();
        for (Map.Entry<AbstractQuest, Progression> expected : before) {
            if (!iterator.hasNext()) return false;
            final var actual = iterator.next();
            if (actual.getKey() != expected.getKey()
                    || actual.getValue() != expected.getValue()) return false;
        }
        return !iterator.hasNext();
    }

    /**
     * Select an actually DIFFERENT quest before charging. All assigned quests,
     * including the slot being rerolled, must be excluded from the random pool.
     */
    public synchronized PreparedReroll prepareSingleReroll(
            int index, Player player, boolean bypassMax) {
        final List<AbstractQuest> ordered = new ArrayList<>(quests.keySet());
        if (index < 0 || index >= ordered.size()) return null;

        final AbstractQuest oldQuest = ordered.get(index);
        final Progression oldProgression = quests.get(oldQuest);
        if (!isRerollAllowedProgression(oldProgression, player)) return null;
        if (!bypassMax && !isRerollAllowedMaximum(player)) return null;

        final String categoryName = oldQuest.getCategoryName();
        final Category category = CategoriesLoader.getCategoryByName(categoryName);
        if (category == null) {
            PluginLogger.error("An error occurred while rerolling a quest. The category is null.");
            return null;
        }

        // Prior code removed oldQuest from this exclusion set, so a paid
        // reroll could silently redraw the exact same quest.
        final Set<AbstractQuest> excluded = new HashSet<>(quests.keySet());
        final long selectionStarted = System.nanoTime();
        final AbstractQuest replacement = QuestsManager.getRandomQuestForPlayer(excluded, category, player);
        Debugger.write("PlayerQuests: reroll selection for " + player.getName() + " in category " + categoryName
                + " completed in " + ((System.nanoTime() - selectionStarted) / 1_000_000.0D) + " ms.");
        if (replacement == null) {
            final String msg = QuestsMessages.NO_AVAILABLE_QUESTS_IN_CATEGORY.toString();
            if (msg != null) player.sendMessage(msg.replace("%category%", categoryName));
            return null;
        }

        final LinkedHashMap<AbstractQuest, Progression> updated = new LinkedHashMap<>();
        for (int i = 0; i < ordered.size(); i++) {
            final AbstractQuest quest = ordered.get(i);
            if (i == index) updated.put(replacement, QuestsManager.createFreshProgression(replacement));
            else updated.put(quest, quests.get(quest));
        }
        return new PreparedReroll(this, snapshotAssignments(quests), updated, oldQuest, false);
    }

    /**
     * Select the entire new set atomically before payment. A missing candidate
     * leaves the current quests and wallet unchanged, with no refund needed.
     */
    public synchronized PreparedReroll prepareAllReroll(Player player, boolean bypassMax) {
        if (quests.isEmpty()) return null;
        if (!bypassMax && !isRerollAllowedMaximum(player)) return null;

        final List<AbstractQuest> ordered = new ArrayList<>(quests.keySet());
        if (RerollNotAchieved.isRerollIfNotAchieved()) {
            for (AbstractQuest quest : ordered) {
                if (!isRerollAllowedProgression(quests.get(quest), player)) return null;
            }
        }

        final Set<AbstractQuest> excluded = new HashSet<>(quests.keySet());
        final Map<String, List<AbstractQuest>> candidatesByCategory = new HashMap<>();
        final List<AbstractQuest> replacements = new ArrayList<>(ordered.size());
        final long selectionStarted = System.nanoTime();

        for (AbstractQuest oldQuest : ordered) {
            final String categoryName = oldQuest.getCategoryName();
            final Category category = CategoriesLoader.getCategoryByName(categoryName);
            if (category == null) {
                PluginLogger.error("An error occurred while rerolling all quests. Category " + categoryName + " is null.");
                return null;
            }

            List<AbstractQuest> candidates = candidatesByCategory.get(categoryName);
            if (candidates == null) {
                candidates = QuestsManager.getEligibleQuestsForPlayer(excluded, category, player);
                candidatesByCategory.put(categoryName, candidates);
            }

            final AbstractQuest replacement = QuestsManager.weightedPick(candidates);
            if (replacement == null) {
                final String msg = QuestsMessages.NO_AVAILABLE_QUESTS_IN_CATEGORY.toString();
                if (msg != null) player.sendMessage(msg.replace("%category%", categoryName));
                return null;
            }
            replacements.add(replacement);
            candidates.remove(replacement);
        }

        Debugger.write("PlayerQuests: reroll-all selected " + replacements.size() + " replacements across "
                + candidatesByCategory.size() + " categories for " + player.getName() + " in "
                + ((System.nanoTime() - selectionStarted) / 1_000_000.0D) + " ms.");

        final LinkedHashMap<AbstractQuest, Progression> updated = new LinkedHashMap<>();
        for (AbstractQuest quest : replacements) {
            updated.put(quest, QuestsManager.createFreshProgression(quest));
        }
        return new PreparedReroll(this, snapshotAssignments(quests), updated, null, true);
    }

    /**
     * Apply only the selected plan to the SAME assignments. If an economy
     * callback changed the quest set after payment, the caller must invoke
     * its existing checked refund path rather than applying stale changes.
     */
    public synchronized boolean applyPreparedReroll(
            PreparedReroll plan, Player player, boolean bypassMax) {
        if (plan == null || plan.owner != this || !assignmentsMatch(quests, plan.before)) return false;
        if (!bypassMax && !isRerollAllowedMaximum(player)) return false;

        if (plan.all) {
            if (RerollNotAchieved.isRerollIfNotAchieved()) {
                for (Progression progression : quests.values()) {
                    if (!isRerollAllowedProgression(progression, player)) return false;
                }
            }
            quests.clear();
            quests.putAll(plan.after);
            achievedQuests = 0;
            achievedQuestsByCategory.clear();
        } else {
            if (plan.replacedQuest == null) return false;
            final Progression old = quests.get(plan.replacedQuest);
            if (old == null || !isRerollAllowedProgression(old, player)
                    || plan.after.size() != quests.size()) return false;
            quests.clear();
            quests.putAll(plan.after);
            if (old.isAchieved()) {
                decrementCurrentAchievement(plan.replacedQuest.getCategoryName());
            }
        }
        if (!bypassMax) recentRerolls++;
        return true;
    }

    /** Retained for integrations calling the former all-in-one reroll method. */
    public synchronized boolean rerollQuest(int index, Player player, boolean bypassMax) {
        final PreparedReroll plan = prepareSingleReroll(index, player, bypassMax);
        return plan != null && applyPreparedReroll(plan, player, bypassMax);
    }

    /** One successful reroll-all action consumes one daily reroll, not one per quest. */
    public synchronized boolean rerollAll(Player player, boolean bypassMax) {
        final PreparedReroll plan = prepareAllReroll(player, bypassMax);
        return plan != null && applyPreparedReroll(plan, player, bypassMax);
    }

    private boolean isRerollAllowedProgression(Progression progression, Player player) {
        if (progression != null && progression.isAchieved() && RerollNotAchieved.isRerollIfNotAchieved()) {
            final String msg = QuestsMessages.CANNOT_REROLL_IF_ACHIEVED.toString();
            if (msg != null) player.sendMessage(msg);
            return false;
        }
        return true;
    }

    private boolean isRerollAllowedMaximum(Player player) {
        int max = RerollMaximum.getMaxRerolls();
        if (max > 0 && recentRerolls >= max) {
            final String msg = QuestsMessages.CANNOT_REROLL_IF_MAX.toString();
            if (msg != null) player.sendMessage(msg);
            return false;
        }
        return true;
    }

    public synchronized ReplaceResult setQuestAtIndex(int index, AbstractQuest newQuest) {
        final List<AbstractQuest> ordered = new ArrayList<>(quests.keySet());
        if (index < 0 || index >= ordered.size()) return ReplaceResult.INVALID_INDEX;
        if (quests.containsKey(newQuest)) return ReplaceResult.ALREADY_PRESENT;

        final AbstractQuest oldQuest = ordered.get(index);
        final Progression oldProgression = quests.get(oldQuest);
        replaceAtIndex(index, newQuest);
        if (oldProgression != null && oldProgression.isAchieved()) {
            decrementCurrentAchievement(oldQuest.getCategoryName());
        }
        return ReplaceResult.SUCCESS;
    }

    private void replaceAtIndex(int index, AbstractQuest newQuest) {
        final List<AbstractQuest> ordered = new ArrayList<>(quests.keySet());
        final LinkedHashMap<AbstractQuest, Progression> updated = new LinkedHashMap<>();
        for (int i = 0; i < ordered.size(); i++) {
            AbstractQuest quest = ordered.get(i);
            if (i == index) updated.put(newQuest, QuestsManager.createFreshProgression(newQuest));
            else updated.put(quest, quests.get(quest));
        }
        quests.clear();
        quests.putAll(updated);
    }

    private void decrementCurrentAchievement(String category) {
        achievedQuests = Math.max(0, achievedQuests - 1);
        int categoryCount = achievedQuestsByCategory.getOrDefault(category, 0);
        if (categoryCount <= 1) achievedQuestsByCategory.remove(category);
        else achievedQuestsByCategory.put(category, categoryCount - 1);
    }

    private int countQuestsInCategory(String categoryName) {
        int total = 0;
        for (AbstractQuest quest : quests.keySet()) {
            if (quest.getCategoryName().equalsIgnoreCase(categoryName)) total++;
        }
        return total;
    }

    public void decreaseAchievedQuests() {
        achievedQuests = Math.max(0, achievedQuests - 1);
    }

    public void setAchievedQuests(int value) {
        achievedQuests = Math.max(0, value);
    }

    public void setTotalAchievedQuests(int value) {
        totalAchievedQuests = Math.max(0, value);
    }

    public void setRecentRerolls(int value) {
        recentRerolls = Math.max(0, value);
    }

    public void setTotalCategoryAchievedQuests(String category, int value) {
        totalAchievedQuestsByCategory.put(category, Math.max(0, value));
    }

    public void setTotalAchievedQuestsByCategory(Map<String, Integer> totals) {
        totalAchievedQuestsByCategory.clear();
        if (totals != null) totalAchievedQuestsByCategory.putAll(totals);
    }

    public void addTotalAchievedQuests(int amount) {
        totalAchievedQuests = Math.max(0, totalAchievedQuests + amount);
    }

    public void addRecentReroll(int amount) {
        recentRerolls = Math.max(0, recentRerolls + amount);
    }

    public void addTotalCategoryAchievedQuests(String category, int amount) {
        totalAchievedQuestsByCategory.merge(category, amount, Integer::sum);
        totalAchievedQuestsByCategory.computeIfPresent(category, (key, value) -> Math.max(0, value));
    }

    public void removeTotalAchievedQuests(int amount) {
        totalAchievedQuests = Math.max(totalAchievedQuests - amount, 0);
    }

    public void removeTotalCategoryAchievedQuests(String category, int amount) {
        totalAchievedQuestsByCategory.put(category,
                Math.max(totalAchievedQuestsByCategory.getOrDefault(category, 0) - amount, 0));
    }

    public int getAchievedQuests() {
        return achievedQuests;
    }

    public int getTotalAchievedQuests() {
        return totalAchievedQuests;
    }

    public int getRecentlyRolled() {
        return recentRerolls;
    }

    public Map<AbstractQuest, Progression> getQuests() {
        return quests;
    }

    public Map<String, Integer> getTotalAchievedQuestsByCategory() {
        return totalAchievedQuestsByCategory;
    }

    public int getTotalAchievedQuestsByCategory(String category) {
        return totalAchievedQuestsByCategory.getOrDefault(category, 0);
    }
}
