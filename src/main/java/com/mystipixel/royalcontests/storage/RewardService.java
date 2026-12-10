package com.mystipixel.royalcontests.storage;

import com.mystipixel.royalcontests.config.Lang;
import com.mystipixel.royalcontests.config.Settings;
import com.mystipixel.royalcontests.config.Text;
import com.mystipixel.royalcontests.contest.Bracket;
import com.mystipixel.royalcontests.contest.BracketTable;
import com.mystipixel.royalcontests.storage.Records.PendingReward;
import com.mystipixel.royalcontests.storage.Records.Result;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Results, stats and rewards for a finished contest.
 *
 * <p>A reward is saved with its placeholders already filled in, so editing {@code brackets.yml} later
 * never changes a reward someone has already earned.
 */
public final class RewardService {

    private static final String MESSAGE_PREFIX = "[message] ";

    private final Plugin plugin;
    private final Database database;
    private final Settings settings;
    private final Lang lang;
    private final BracketTable brackets;
    private final StatsCache cache;
    // rewards being claimed right now, so a double-click doesn't reach the database twice
    private final Set<Integer> claiming = new HashSet<>();

    public RewardService(Plugin plugin, Database database, Settings settings, Lang lang,
                         BracketTable brackets, StatsCache cache) {
        this.plugin = plugin;
        this.database = database;
        this.settings = settings;
        this.lang = lang;
        this.brackets = brackets;
        this.cache = cache;
    }

    /** One placing of a finished contest; {@code bracket} is null below the brackets. */
    public record Placing(Result result, String eventName, Bracket bracket, String cropName) {
    }

    /**
     * Record a finished contest: each result row, the players' stats, and a reward for everyone who
     * reached a bracket, in one database task.
     *
     * @param shuttingDown true when the contest is ending because the server is stopping; rewards are
     *                     then always left to claim, never auto-claimed into a player who is leaving
     */
    public void record(List<Placing> placings, boolean shuttingDown) {
        if (placings.isEmpty()) {
            return;
        }
        List<Database.Placing> rows = new ArrayList<>(placings.size());
        for (Placing placing : placings) {
            rows.add(new Database.Placing(placing.result(), reward(placing)));
        }
        database.record(rows, brackets::rank).thenAccept(recorded -> onMain(() -> {
            for (int i = 0; i < rows.size(); i++) {
                announce(placings.get(i), rows.get(i).reward(), recorded.get(i), shuttingDown);
            }
        }));
    }

    private PendingReward reward(Placing placing) {
        Result result = placing.result();
        Bracket bracket = placing.bracket();
        return bracket == null ? null : new PendingReward(-1, result.player(), result.playerName(),
                placing.eventName(), result.crop(), result.score(), result.score(), bracket.id(),
                bracket.displayName(), result.position(), result.total(),
                actions(bracket, result, placing.cropName()), System.currentTimeMillis());
    }

    private void announce(Placing placing, PendingReward reward, Database.Recorded recorded, boolean shuttingDown) {
        Result result = placing.result();
        cache.invalidate(result.player());
        Player player = Bukkit.getPlayer(result.player());
        if (player == null) {
            return;
        }
        if (recorded.newBest()) {
            lang.send(player, "personal-best", "%crop%", placing.cropName(), "%score%", String.valueOf(result.score()));
        }
        if (reward == null || recorded.rewardId() <= 0) {
            return;
        }
        if (settings.autoClaim() && !shuttingDown) {
            claim(player, withId(reward, recorded.rewardId()), ignored -> { });
        } else {
            lang.send(player, "reward-waiting", "%bracket%", placing.bracket().displayName(),
                    "%crop%", placing.cropName());
        }
    }

    private static PendingReward withId(PendingReward r, int id) {
        return new PendingReward(id, r.player(), r.playerName(), r.eventName(), r.crop(), r.score(),
                r.personalBest(), r.bracket(), r.bracketDisplay(), r.position(), r.total(), r.actions(), r.timestamp());
    }

    private static List<String> actions(Bracket bracket, Result result, String cropName) {
        String[] placeholders = {"%player%", result.playerName(), "%uuid%", result.player().toString(),
                "%crop%", result.crop(), "%crop_name%", cropName, "%score%", String.valueOf(result.score()),
                "%position%", String.valueOf(result.position()), "%participants%", String.valueOf(result.total()),
                "%bracket%", bracket.id()};
        List<String> out = new ArrayList<>();
        for (String command : bracket.commands()) {
            // "||" separates actions in storage, so it cannot appear inside one.
            out.add(Text.fill(command, placeholders).replace("||", "|"));
        }
        for (String message : bracket.messages()) {
            out.add(MESSAGE_PREFIX + Text.fill(message, placeholders).replace("||", "|"));
        }
        return out;
    }

    /**
     * Claim one reward. The database flips it to claimed atomically before its actions run, so a reward
     * pays out once however fast someone clicks. If not one of its commands could run (the plugin that
     * provides them is missing), the claim is undone so the player can claim it again once it is fixed.
     */
    public void claim(Player player, PendingReward reward, Consumer<Boolean> done) {
        if (!claiming.add(reward.id())) {
            done.accept(false);
            return;
        }
        database.claim(reward.id(), player.getUniqueId()).whenComplete((won, error) -> onMain(() -> {
            boolean ok = error == null && Boolean.TRUE.equals(won);
            if (!ok) {
                claiming.remove(reward.id());
                done.accept(false);
                return;
            }
            Outcome outcome = run(player, reward);
            if (outcome.nothingGiven()) {
                // keep it in `claiming` until the undo lands, so a second click can't slip in between
                database.unclaim(reward.id(), player.getUniqueId()).whenComplete((undone, undoError) -> onMain(() -> {
                    claiming.remove(reward.id());
                    cache.invalidate(player.getUniqueId());
                    boolean putBack = undoError == null && Boolean.TRUE.equals(undone);
                    if (!putBack) {
                        plugin.getLogger().warning("Reward #" + reward.id() + " of " + player.getName()
                                + " could not be put back after its commands failed; it stays claimed.");
                    }
                    lang.send(player, putBack ? "reward-failed" : "reward-failed-lost",
                            "%bracket%", reward.bracketDisplay(), "%event%", reward.eventName());
                    done.accept(false);
                }));
                return;
            }
            claiming.remove(reward.id());
            outcome.sendMessages(player);
            cache.invalidate(player.getUniqueId());
            settings.playSound(player, "claim");
            lang.send(player, "reward-claimed", "%bracket%", reward.bracketDisplay(),
                    "%event%", reward.eventName());
            if (outcome.failed() > 0) {
                // every command failed, though one at least existed and may have run before it threw
                lang.send(player, outcome.failed() == outcome.commands() ? "reward-failed-lost" : "reward-partly-failed", "%bracket%", reward.bracketDisplay(),
                        "%event%", reward.eventName());
            }
            done.accept(true);
        }));
    }

    public void claimAll(Player player, Consumer<Integer> done) {
        database.pending(player.getUniqueId()).thenAccept(rewards -> onMain(() -> {
            if (rewards.isEmpty()) {
                done.accept(0);
                return;
            }
            int[] claimed = {0};
            int[] remaining = {rewards.size()};
            for (PendingReward reward : rewards) {
                claim(player, reward, ok -> {
                    if (ok) {
                        claimed[0]++;
                    }
                    if (--remaining[0] == 0) {
                        done.accept(claimed[0]);
                    }
                });
            }
        }));
    }

    /** What running a reward's actions did: commands that failed, and the messages still to send. */
    record Outcome(int commands, int failed, int unknown, List<String> messages) {

        /**
         * No command of the reward exists, so nothing ran and the player got nothing. A command that
         * exists but threw may have given something first, so it never counts here; nor does a reward
         * made of messages alone.
         */
        boolean nothingGiven() {
            return commands > 0 && unknown == commands;
        }

        void sendMessages(Player player) {
            for (String message : messages) {
                player.sendMessage(Text.color(message));
            }
        }
    }

    private Outcome run(Player player, PendingReward reward) {
        int commands = 0;
        int failed = 0;
        int unknown = 0;
        List<String> messages = new ArrayList<>();
        for (String action : reward.actions()) {
            String line = action.replace("%player%", player.getName());
            if (line.startsWith(MESSAGE_PREFIX)) {
                messages.add(line.substring(MESSAGE_PREFIX.length()));
                continue;
            }
            if (line.isBlank()) {
                continue;
            }
            commands++;
            String command = line.startsWith("/") ? line.substring(1) : line;
            String where = "Reward #" + reward.id() + " (" + reward.bracket() + ", "
                    + reward.eventName().replaceAll("(?i)[&\u00a7][0-9a-fk-orx]", "")
                    + ") for " + player.getName();
            try {
                // false only when no plugin provides the command
                if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                    failed++;
                    unknown++;
                    plugin.getLogger().warning(where + ": unknown command: " + command);
                }
            } catch (RuntimeException error) {
                failed++;
                plugin.getLogger().log(java.util.logging.Level.WARNING, where + ": command failed: " + command, error);
            }
        }
        return new Outcome(commands, failed, unknown, messages);
    }

    /**
     * Warn about bracket commands no plugin provides, so a broken reward shows up in the log before a
     * player claims it. Run it after the server has finished loading, since some plugins register
     * their commands late.
     */
    public void checkCommands() {
        for (Bracket bracket : brackets.all()) {
            for (String root : missingRoots(bracket.commands(),
                    name -> Bukkit.getCommandMap().getCommand(name) != null)) {
                plugin.getLogger().warning("Bracket '" + bracket.id() + "' runs /" + root
                        + ", but no plugin provides that command; players who claim it would get nothing."
                        + " Fix brackets.yml and run /royalcontests reload.");
            }
        }
    }

    /** The command names in {@code commands} that {@code known} doesn't recognise, each once, in order. */
    static List<String> missingRoots(List<String> commands, java.util.function.Predicate<String> known) {
        List<String> missing = new ArrayList<>();
        for (String command : commands) {
            String line = command.strip();
            if (line.startsWith("/")) {
                line = line.substring(1);
            }
            if (line.isEmpty()) {
                continue;
            }
            int space = line.indexOf(' ');
            String root = (space < 0 ? line : line.substring(0, space)).toLowerCase(java.util.Locale.ROOT);
            if (!known.test(root) && !missing.contains(root)) {
                missing.add(root);
            }
        }
        return missing;
    }

    public Database database() {
        return database;
    }

    private void onMain(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    /** Whether a reward belongs to this player, checked before claiming from a menu slot. */
    public static boolean owns(PendingReward reward, UUID player) {
        return reward.player().equals(player);
    }
}
