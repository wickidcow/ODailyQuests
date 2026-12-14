package com.ordwen.odailyquests.quests.features;

import com.ordwen.odailyquests.configuration.essentials.RerollMaximum;
import com.ordwen.odailyquests.enums.QuestsMessages;
import com.ordwen.odailyquests.enums.QuestsPermissions;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Shared player reroll logic used by commands and the reroll GUI. */
public final class RerollService {

    private RerollService() {}

    /**
     * Identity of the assignment visible when a reroll GUI was opened.
     * Progress may increase without invalidating the view, but replacing
     * the quest, its Progression, the slot order, or the player set does.
     */
    public static final class AssignmentToken {
        private record Entry(AbstractQuest quest, Progression progression) {}

        private final PlayerQuests playerQuests;
        private final List<Entry> entries;

        private AssignmentToken(PlayerQuests playerQuests) {
            this.playerQuests = playerQuests;
            final List<Entry> captured = new ArrayList<>();
            playerQuests.getQuests().forEach((quest, progression) ->
                    captured.add(new Entry(quest, progression)));
            entries = List.copyOf(captured);
        }

        public List<AbstractQuest> questOrder() {
            return entries.stream().map(Entry::quest).toList();
        }

        public boolean matches(PlayerQuests current) {
            if (current == null || current != playerQuests) return false;
            final var live = current.getQuests().entrySet().iterator();
            for (Entry expected : entries) {
                if (!live.hasNext()) return false;
                final var actual = live.next();
                if (actual.getKey() != expected.quest()
                        || actual.getValue() != expected.progression()) return false;
            }
            return !live.hasNext();
        }

        public boolean matchesCurrent(Player player) {
            return matches(QuestsManager.getActiveQuests().get(player.getName()));
        }
    }

    public static AssignmentToken capture(PlayerQuests playerQuests) {
        return playerQuests == null ? null : new AssignmentToken(playerQuests);
    }

    private static boolean tokenCurrentOrExplain(Player player, AssignmentToken token) {
        if (token == null || token.matchesCurrent(player)) return true;
        player.sendMessage(ChatColor.RED + "Your daily quests changed since opening the reroll menu. Reopen it.");
        return false;
    }

    public static boolean canRerollToday(Player player, boolean sendMessage) {
        final PlayerQuests playerQuests = QuestsManager.getActiveQuests().get(player.getName());
        if (playerQuests == null) return false;
        if (player.hasPermission(QuestsPermissions.QUESTS_PLAYER_BYPASS_REROLL_LIMIT.get())) return true;

        final int max = RerollMaximum.getMaxRerolls();
        final boolean allowed = max <= 0 || playerQuests.getRecentlyRolled() < max;
        if (!allowed && sendMessage) {
            final String msg = QuestsMessages.CANNOT_REROLL_IF_MAX.toString();
            if (msg != null) player.sendMessage(msg);
        }
        return allowed;
    }

    public static boolean rerollOne(Player player, int oneBasedIndex) {
        return rerollOne(player, oneBasedIndex, null);
    }

    /** A GUI token ensures an old slot cannot reroll a new assignment. */
    public static boolean rerollOne(Player player, int oneBasedIndex, AssignmentToken token) {
        if (!tokenCurrentOrExplain(player, token)) return false;
        final PlayerQuests playerQuests = QuestsManager.getActiveQuests().get(player.getName());
        if (playerQuests == null || oneBasedIndex < 1 || oneBasedIndex > playerQuests.getQuests().size()) {
            final String msg = QuestsMessages.INVALID_QUEST_INDEX.toString();
            if (msg != null) player.sendMessage(msg);
            return false;
        }
        if (!canRerollToday(player, true)) return false;

        final boolean bypass = player.hasPermission(QuestsPermissions.QUESTS_PLAYER_BYPASS_REROLL_LIMIT.get());
        final int before = playerQuests.getRecentlyRolled();
        final PlayerQuests.PreparedReroll plan =
                playerQuests.prepareSingleReroll(oneBasedIndex - 1, player, bypass);
        if (plan == null) return false;

        final RerollCostService.Payment payment = bypass ? RerollCostService.Payment.free() : RerollCostService.tryCharge(player);
        if (payment == null) return false;

        // Vault callbacks may synchronously replace a daily quest set.
        // A paid reroll must never be applied to that different assignment.
        if (QuestsManager.getActiveQuests().get(player.getName()) != playerQuests
                || !tokenCurrentOrExplain(player, token)) {
            // A Vault callback can replace the whole player state, even when
            // command rerolls have no GUI token.
            RerollCostService.refund(player, payment);
            return false;
        }
        if (!playerQuests.applyPreparedReroll(plan, player, bypass)) {
            RerollCostService.refund(player, payment);
            return false;
        }

        RerollCostService.sendChargedMessage(player, payment);
        final String msg = QuestsMessages.QUEST_REROLLED.toString();
        if (msg != null) {
            final int max = RerollMaximum.getMaxRerolls();
            final int remaining = max <= 0 ? -1 : Math.max(0, max - (before + 1));
            player.sendMessage(msg.replace("%index%", String.valueOf(oneBasedIndex))
                    .replace("%remaining%", String.valueOf(remaining)));
        }
        return true;
    }

    public static boolean rerollAll(Player player) {
        return rerollAll(player, null);
    }

    /** A stale GUI must not reroll a different daily quest set. */
    public static boolean rerollAll(Player player, AssignmentToken token) {
        if (!tokenCurrentOrExplain(player, token)) return false;
        final PlayerQuests playerQuests = QuestsManager.getActiveQuests().get(player.getName());
        if (playerQuests == null || playerQuests.getQuests().isEmpty()) return false;
        if (!canRerollToday(player, true)) return false;

        final boolean bypass = player.hasPermission(QuestsPermissions.QUESTS_PLAYER_BYPASS_REROLL_LIMIT.get());
        final PlayerQuests.PreparedReroll plan = playerQuests.prepareAllReroll(player, bypass);
        if (plan == null) return false;

        final RerollCostService.Payment payment = bypass ? RerollCostService.Payment.free() : RerollCostService.tryCharge(player);
        if (payment == null) return false;

        if (QuestsManager.getActiveQuests().get(player.getName()) != playerQuests
                || !tokenCurrentOrExplain(player, token)) {
            // A Vault callback can replace the whole player state, even when
            // command rerolls have no GUI token.
            RerollCostService.refund(player, payment);
            return false;
        }
        if (!playerQuests.applyPreparedReroll(plan, player, bypass)) {
            RerollCostService.refund(player, payment);
            return false;
        }

        RerollCostService.sendChargedMessage(player, payment);
        player.sendMessage(ChatColor.AQUA + "All daily quests have been rerolled. "
                + ChatColor.GRAY + "Your daily reroll has been used.");
        return true;
    }
}
