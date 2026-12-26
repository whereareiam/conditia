package me.whereareiam.conditia;

import me.whereareiam.conditia.model.Alternative;
import me.whereareiam.conditia.model.Line;
import me.whereareiam.conditia.result.Outcome;
import me.whereareiam.conditia.result.Reason;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;

/**
 * A kind of condition that configs can name, such as {@code permission} or {@code nearby}. A type is a class
 * implementing one of three shapes, chosen by how many parts of a place it is about:
 *
 * <ul>
 *   <li>{@link Plain}: about no part, such as {@code time} or {@code chance};</li>
 *   <li>{@link Single}: about one part, such as {@code permission} of a player or {@code channel-type} of an
 *       interaction;</li>
 *   <li>{@link Pair}: about two parts, such as {@code nearby} for a sender and a recipient;</li>
 *   <li>{@link Recording}: about one part, holding by what it recorded of that part on its line before, such as a
 *       {@code cooldown}; it records only when the host says the check's action happened.</li>
 * </ul>
 *
 * <p>These shapes answer at once, from what the host holds in memory, and every place accepts them. A type that has
 * to ask a service first implements the same shape under {@link Deferred}; only a {@link DeferredPlace} accepts it,
 * never a {@link Place}.</p>
 *
 * <p>Conditia decides at binding which parts a condition is about, so a type's code gets them as plain typed
 * parameters:</p>
 *
 * <pre>{@code
 * public final class PermissionCondition implements ConditionType.Single<Player, PermissionCondition.Settings> {
 *     public record Settings(List<String> nodes) {}
 *
 *     public String name() { return "permission"; }
 *     public Class<Player> subject() { return Player.class; }
 *     public Class<Settings> settings() { return Settings.class; }
 *
 *     public Outcome holds(Player player, Settings settings) {
 *         return Outcome.when(settings.nodes().stream().allMatch(player::hasPermission));
 *     }
 * }
 * }</pre>
 *
 * @param <S> the settings a condition of this type is written with, usually a record
 */
public sealed interface ConditionType<S> permits ConditionType.Plain, ConditionType.Single, ConditionType.Pair, ConditionType.Recording, ConditionType.Deferred {
	/**
	 * The name configs use for this type, in lower case with dashes, such as {@code channel-type}. A type registered
	 * through an owner's scope is known as {@code <owner>:<name>}.
	 *
	 * @return the type's name
	 */
	@NotNull String name();

	/**
	 * The class a condition's settings are read into. A bare value in a config ({@code permission: chat.global})
	 * fills the settings' only component, or the one {@link #main()} names. A type that takes no settings returns
	 * {@code NoSettings.class}; its value then names the parts it is about.
	 *
	 * @return the settings class
	 */
	@NotNull Class<S> settings();

	/**
	 * The component of the settings that a bare value fills, for settings with more than one component.
	 *
	 * @return the component's name, or empty when the settings have a single component or take no bare value
	 */
	default @NotNull Optional<String> main() {
		return Optional.empty();
	}

	/**
	 * Other settings a condition uses for whoever meets a list of conditions its settings hold, such as a shorter
	 * duration for some players. The list is bound with the condition, at the same place and about the condition's
	 * part, so a mistake in it stops startup with its path; the type is handed the settings that count and never
	 * checks a list itself.
	 *
	 * <p>The last alternative whose list holds counts, and the settings themselves when none does. Alternatives of
	 * an alternative's settings are not asked for. A list that cannot be checked makes the condition broken.</p>
	 *
	 * @param settings the settings as the config has them
	 * @return the alternatives in the config's order, empty when the settings hold no list
	 */
	default @NotNull List<Alternative<S>> alternatives(@NotNull S settings) {
		return List.of();
	}

	/**
	 * The reasons this type may fail or pass with, so a host can check at startup that each has a text in every
	 * language.
	 *
	 * @return the reason classes, empty when the type gives no reason
	 * @see Reason#key(String, Class)
	 */
	default @NotNull Set<Class<? extends Reason>> reasons() {
		return Set.of();
	}

	/**
	 * A type about no part of a place, answering at once.
	 *
	 * @param <S> the settings
	 */
	non-sealed interface Plain<S> extends ConditionType<S> {
		/**
		 * Tells whether the condition holds now.
		 *
		 * @param settings the condition's settings
		 * @return the outcome; throwing makes the check broken
		 */
		@NotNull Outcome holds(@NotNull S settings);
	}

	/**
	 * A type about one part of a place, such as a player or an interaction, answering at once.
	 *
	 * @param <T> the type of the part
	 * @param <S> the settings
	 */
	non-sealed interface Single<T, S> extends ConditionType<S> {
		/**
		 * The class of the part this type is about; a part fits when its type is this class or a subtype.
		 *
		 * @return the subject class
		 */
		@NotNull Class<T> subject();

		/**
		 * Tells whether the condition holds for the subject.
		 *
		 * @param subject  the part's value in the situation being checked
		 * @param settings the condition's settings
		 * @return the outcome; throwing makes the check broken
		 */
		@NotNull Outcome holds(@NotNull T subject, @NotNull S settings);
	}

	/**
	 * A type about one part of a place that holds by what it recorded before, such as a {@code cooldown} that holds
	 * until the line was used too recently. It answers at once, so every place accepts it.
	 *
	 * <p>Checking records nothing. When a check passes, its {@link me.whereareiam.conditia.result.Verdict.Passed
	 * Passed} verdict carries the recordings of the conditions of this shape that decided it, and the host calls
	 * {@link me.whereareiam.conditia.result.Verdict.Passed#record() record()} once the action the check allowed
	 * happened, such as a message being sent. A condition that did not decide the check records nothing: one in a
	 * branch of an {@code any} that was not taken, or one inside a {@code not}, which held only by failing.</p>
	 *
	 * <pre>{@code
	 * public Outcome holds(Player player, Settings settings, Line line) {
	 *     return Outcome.when(!usedWithin(player, line, settings.duration()));
	 * }
	 *
	 * public void record(Player player, Settings settings, Line line) {
	 *     uses.put(player, line, clock.instant());
	 * }
	 * }</pre>
	 *
	 * @param <T> the type of the part
	 * @param <S> the settings
	 */
	non-sealed interface Recording<T, S> extends ConditionType<S> {
		/**
		 * The class of the part this type is about; a part fits when its type is this class or a subtype.
		 *
		 * @return the subject class
		 */
		@NotNull Class<T> subject();

		/**
		 * Tells whether the condition holds for the subject on its line.
		 *
		 * @param subject  the part's value in the situation being checked
		 * @param settings the condition's settings
		 * @param line     the line the condition stands on
		 * @return the outcome; throwing makes the check broken
		 */
		@NotNull Outcome holds(@NotNull T subject, @NotNull S settings, @NotNull Line line);

		/**
		 * Records that the action a passed check allowed happened, for the subject on the condition's line.
		 *
		 * @param subject  the part's value in the situation that was checked
		 * @param settings the condition's settings
		 * @param line     the line the condition stands on
		 */
		void record(@NotNull T subject, @NotNull S settings, @NotNull Line line);
	}

	/**
	 * A type about two parts of a place, such as a sender and a recipient, answering at once.
	 *
	 * @param <A> the type of the first part
	 * @param <B> the type of the second part
	 * @param <S> the settings
	 */
	non-sealed interface Pair<A, B, S> extends ConditionType<S> {
		/**
		 * The class of the first part.
		 *
		 * @return the first part's class
		 */
		@NotNull Class<A> first();

		/**
		 * The class of the second part.
		 *
		 * @return the second part's class
		 */
		@NotNull Class<B> second();

		/**
		 * Tells whether the condition holds for the two parts.
		 *
		 * @param first    the first part's value
		 * @param second   the second part's value
		 * @param settings the condition's settings
		 * @return the outcome; throwing makes the check broken
		 */
		@NotNull Outcome holds(@NotNull A first, @NotNull B second, @NotNull S settings);
	}

	/**
	 * A type that answers later, because it asks a service such as a database or another server. Its conditions
	 * bind only to a {@link DeferredPlace}; a {@link Place} that names one cannot be bound.
	 *
	 * @param <S> the settings
	 */
	sealed interface Deferred<S> extends ConditionType<S> permits Deferred.Plain, Deferred.Single, Deferred.Pair {
		/**
		 * A type about no part of a place, answering later.
		 *
		 * @param <S> the settings
		 */
		non-sealed interface Plain<S> extends Deferred<S> {
			/**
			 * Tells whether the condition holds now.
			 *
			 * @param settings the condition's settings
			 * @return a stage that completes with the outcome; completing exceptionally makes the check broken
			 */
			@NotNull CompletionStage<Outcome> holds(@NotNull S settings);
		}

		/**
		 * A type about one part of a place, answering later.
		 *
		 * @param <T> the type of the part
		 * @param <S> the settings
		 */
		non-sealed interface Single<T, S> extends Deferred<S> {
			/**
			 * The class of the part this type is about; a part fits when its type is this class or a subtype.
			 *
			 * @return the subject class
			 */
			@NotNull Class<T> subject();

			/**
			 * Tells whether the condition holds for the subject.
			 *
			 * @param subject  the part's value in the situation being checked
			 * @param settings the condition's settings
			 * @return a stage that completes with the outcome; completing exceptionally makes the check broken
			 */
			@NotNull CompletionStage<Outcome> holds(@NotNull T subject, @NotNull S settings);
		}

		/**
		 * A type about two parts of a place, answering later.
		 *
		 * @param <A> the type of the first part
		 * @param <B> the type of the second part
		 * @param <S> the settings
		 */
		non-sealed interface Pair<A, B, S> extends Deferred<S> {
			/**
			 * The class of the first part.
			 *
			 * @return the first part's class
			 */
			@NotNull Class<A> first();

			/**
			 * The class of the second part.
			 *
			 * @return the second part's class
			 */
			@NotNull Class<B> second();

			/**
			 * Tells whether the condition holds for the two parts.
			 *
			 * @param first    the first part's value
			 * @param second   the second part's value
			 * @param settings the condition's settings
			 * @return a stage that completes with the outcome; completing exceptionally makes the check broken
			 */
			@NotNull CompletionStage<Outcome> holds(@NotNull A first, @NotNull B second, @NotNull S settings);
		}
	}
}
