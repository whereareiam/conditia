package me.whereareiam.conditia.common.binding;

import me.whereareiam.conditia.model.Part;

import java.util.List;

/**
 * What stays the same while requirements are bound to one place.
 *
 * @param parts  the place's parts, the main participant first
 * @param choice decides which of them a condition is about
 * @param timing when the place needs its answer
 */
record Scope(List<Part<?>> parts, PartChoice choice, Timing timing) {
}
