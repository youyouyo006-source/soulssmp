package dev.souls.smp.hook;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;

import ch.njol.skript.Skript;
import ch.njol.skript.lang.Condition;
import ch.njol.skript.lang.Expression;
import ch.njol.skript.lang.ExpressionType;
import ch.njol.skript.lang.SkriptParser.ParseResult;
import ch.njol.skript.lang.util.SimpleExpression;
import ch.njol.util.Kleenean;
import dev.souls.smp.SoulsPlugin;
import dev.souls.smp.data.PlayerProfile;
import dev.souls.smp.service.SoulService;

/**
 * Registers a few read-only Skript expressions. This class is loaded
 * reflectively by SoulsPlugin only after it has found the Skript plugin.
 */
public final class SkriptHook implements PluginHook {
    private static volatile SoulService service;
    private static boolean syntaxRegistered;

    private final SoulsPlugin plugin;

    public SkriptHook(SoulsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    @SuppressWarnings({"deprecation", "removal"})
    public void enable() {
        service = plugin.getSoulService();
        if (syntaxRegistered) {
            return;
        }
        Skript.registerExpression(
                ExprSouls.class,
                Integer.class,
                ExpressionType.PROPERTY,
                "[the] souls of %player%",
                "%player%'[s] souls"
        );
        Skript.registerExpression(
                ExprSoulsRank.class,
                Integer.class,
                ExpressionType.PROPERTY,
                "[the] souls rank of %player%",
                "%player%'[s] souls rank"
        );
        Skript.registerCondition(
                CondEliminated.class,
                "%player% (is|are) eliminated",
                "%player% (is|are)(n't| not) eliminated"
        );
        syntaxRegistered = true;
    }

    @Override
    public void disable() {
        service = null;
    }

    public static final class ExprSouls extends SimpleExpression<Integer> {
        private Expression<Player> player;

        @Override
        @SuppressWarnings("unchecked")
        public boolean init(Expression<?>[] exprs, int matchedPattern, Kleenean isDelayed, ParseResult parseResult) {
            player = (Expression<Player>) exprs[0];
            return true;
        }

        @Override
        protected Integer[] get(Event event) {
            SoulService current = service;
            Player target = player.getSingle(event);
            if (current == null || target == null) {
                return null;
            }
            return new Integer[]{current.getSouls(target.getUniqueId())};
        }

        @Override
        public boolean isSingle() {
            return true;
        }

        @Override
        public Class<? extends Integer> getReturnType() {
            return Integer.class;
        }

        @Override
        public String toString(Event event, boolean debug) {
            return "souls of " + player.toString(event, debug);
        }
    }

    public static final class ExprSoulsRank extends SimpleExpression<Integer> {
        private Expression<Player> player;

        @Override
        @SuppressWarnings("unchecked")
        public boolean init(Expression<?>[] exprs, int matchedPattern, Kleenean isDelayed, ParseResult parseResult) {
            player = (Expression<Player>) exprs[0];
            return true;
        }

        @Override
        protected Integer[] get(Event event) {
            SoulService current = service;
            Player target = player.getSingle(event);
            if (current == null || target == null) {
                return null;
            }
            return new Integer[]{current.rankOf(target.getUniqueId())};
        }

        @Override
        public boolean isSingle() {
            return true;
        }

        @Override
        public Class<? extends Integer> getReturnType() {
            return Integer.class;
        }

        @Override
        public String toString(Event event, boolean debug) {
            return "souls rank of " + player.toString(event, debug);
        }
    }

    public static final class CondEliminated extends Condition {
        private Expression<Player> player;

        @Override
        @SuppressWarnings("unchecked")
        public boolean init(Expression<?>[] exprs, int matchedPattern, Kleenean isDelayed, ParseResult parseResult) {
            player = (Expression<Player>) exprs[0];
            setNegated(matchedPattern == 1);
            return true;
        }

        @Override
        public boolean check(Event event) {
            SoulService current = service;
            if (current == null) {
                return false;
            }
            return player.check(event, target -> current.profile(target.getUniqueId())
                    .map(PlayerProfile::isEliminated)
                    .orElse(false), isNegated());
        }

        @Override
        public String toString(Event event, boolean debug) {
            return player.toString(event, debug) + (isNegated() ? " isn't eliminated" : " is eliminated");
        }
    }
}
