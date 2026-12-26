package me.whereareiam.conditia.model;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;

/**
 * Settings that take the place of a condition's own while a list of conditions holds, such as the shorter duration
 * of a {@code cooldown} for some players. A type reads the list as a component of its settings and names it through
 * {@link me.whereareiam.conditia.ConditionType#alternatives(Object) alternatives}:
 *
 * <pre>{@code
 * - cooldown:
 *     duration: 30s
 *     durations:
 *       - requires: [ { permission: vip } ]      # durations[0].requires
 *         duration: 3s
 * }</pre>
 *
 * @param <S> the settings of the type
 */
@Getter
@ToString
@EqualsAndHashCode
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Alternative<S> {
	/**
	 * Where the list stands below the condition, such as {@code durations[0].requires}, for the paths of its
	 * conditions.
	 */
	private final @NotNull String path;

	/**
	 * What must hold for the settings to be used.
	 */
	private final @NotNull Requirements requires;

	/**
	 * The settings used instead.
	 */
	private final @NotNull S settings;

	/**
	 * Names settings used while a list holds.
	 *
	 * @param path     where the list stands below the condition, such as {@code durations[0].requires}
	 * @param requires what must hold; an empty list always does
	 * @param settings the settings used instead of the condition's own
	 * @param <S>      the settings of the type
	 * @return the alternative
	 */
	public static <S> @NotNull Alternative<S> of(@NotNull String path, @NotNull Requirements requires, @NotNull S settings) {
		return new Alternative<>(path, requires, settings);
	}
}
