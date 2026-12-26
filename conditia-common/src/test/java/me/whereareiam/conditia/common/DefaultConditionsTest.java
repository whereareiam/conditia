package me.whereareiam.conditia.common;

import me.whereareiam.conditia.ConditionScope;
import me.whereareiam.conditia.ConditionType;
import me.whereareiam.conditia.Conditions;
import me.whereareiam.conditia.Place;
import me.whereareiam.conditia.DeferredPlace;
import me.whereareiam.conditia.common.Chat.Player;
import me.whereareiam.conditia.exception.ConditionException;
import me.whereareiam.conditia.model.Situation;
import me.whereareiam.conditia.model.Wording;
import me.whereareiam.conditia.result.Outcome;
import me.whereareiam.conditia.result.Verdict;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;

import static me.whereareiam.conditia.testing.TestRequirements.yaml;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultConditionsTest {
	private static final Player SENDER = new Player("sender", Set.of("chat.global"), 0);
	private static final Player RECIPIENT = new Player("recipient", Set.of("chat.receive"), 40);

	private final Chat.Once once = new Chat.Once();
	private Conditions conditions;

	@BeforeEach
	void setUp() {
		conditions = new DefaultConditions(ConditionsOptions.builder()
				.reader(Chat.SETTINGS)
				.namedLists(Optional.of("audience"))
				.wording(Wording.onFailure("denied"))
				.wording(Wording.onFailure("hint"))
				.build());

		conditions.register(new Chat.Permission());
		conditions.register(new Chat.Nearby());
		conditions.register(new Chat.Ahead());
		conditions.register(new Chat.Owns());
		conditions.register(new Chat.Broken());
		conditions.register(new Chat.Faulty());
		conditions.register(new Chat.Closed());
		conditions.register(once);
	}

	@Test
	void single_WithoutOf_IsAboutTheMainParticipant() {
		assertTrue(check("- permission: chat.global").passed());
		assertFailed("chat.requires[0].permission", "permission", check("- permission: chat.receive"));
	}

	@Test
	void participantBlock_IsAboutItsPart() {
		Verdict verdict = check("""
				- recipient:
				    - permission: chat.receive
				    - not: { permission: chat.global }
				""");

		assertTrue(verdict.passed());
	}

	@Test
	void of_NamesThePart() {
		assertTrue(check("- permission: { nodes: chat.receive, of: recipient }").passed());
	}

	@Test
	void pair_WithoutOf_TakesTheMainParticipantAndTheNextFittingPart() {
		assertTrue(check("- nearby: 50").passed());
		assertFailed("chat.requires[0].nearby", "nearby", check("- nearby: 10"));
	}

	@Test
	void typeWithoutSettings_ItsValueNamesTheParts() {
		assertTrue(check("- ahead: [recipient, sender]").passed());
		assertFailed("chat.requires[0].ahead", "ahead", check("- ahead:"));
	}

	@Test
	void any_HoldsWhenOneHolds_AndReportsItselfWhenNone() {
		assertTrue(check("- any: [permission: chat.admin, permission: chat.global]").passed());
		assertFailed("chat.requires[0].any", "any", check("- any: [permission: chat.admin, permission: chat.mod]"));
	}

	@Test
	void not_ReportsTheConditionInside_WithTheReasonItHeldFor() {
		Verdict.Failed failed = assertFailed("chat.requires[0].not.permission", "permission", check("- not: { permission: chat.global }"));

		assertEquals(Optional.of("permission.held"), failed.key());
		assertEquals(Map.of("nodes", "chat.global"), failed.reason().orElseThrow().values());
		assertEquals(List.of(Chat.SENDER), failed.parts());
	}

	@Test
	void not_OfSeveralConditionsThatHeld_ReportsItself() {
		Verdict.Failed failed = assertFailed("chat.requires[0].not", "not", check("- not: [permission: chat.global, nearby: 50]"));

		assertTrue(failed.reason().isEmpty());
		assertEquals(List.of(Chat.SENDER, Chat.RECIPIENT), failed.parts());
	}

	@Test
	void not_OfAnAny_ReportsTheConditionThatHeld() {
		Verdict verdict = check("- not: { any: [permission: chat.admin, recipient: [permission: chat.receive]] }");

		Verdict.Failed failed = assertFailed("chat.requires[0].not.any[1].recipient[0].permission", "permission", verdict);
		assertEquals(List.of(Chat.RECIPIENT), failed.parts());
	}

	@Test
	void notOfNot_ReportsTheFailureInside() {
		Verdict.Failed failed = assertFailed("chat.requires[0].not.not.permission", "permission", check("- not: { not: { permission: chat.admin } }"));

		assertEquals(Optional.of("permission.missing"), failed.key());
	}

	@Test
	void not_AtAPlaceThatWaits_ReportsTheReasonOfATypeThatAnswersLater() {
		Player customer = new Player("customer", Set.of("chat.global"), 0, Set.of("vip"));
		DeferredPlace place = deferred("- not: { owns: vip }");

		Verdict verdict = place.check(Situation.of(Chat.SENDER, customer).and(Chat.RECIPIENT, RECIPIENT)).toCompletableFuture().join();

		assertEquals(Optional.of("owns.owned"), assertFailed("chat.requires[0].not.owns", "owns", verdict).key());
	}

	@Test
	void not_ThatHolds_LetsTheCheckGoOn() {
		assertTrue(check(place("- not: { permission: chat.admin }")).passed());
		assertFailed("chat.requires[1].permission", "permission", check(place("- not: { permission: chat.admin }\n- permission: chat.receive")));
	}

	@Test
	void check_StopsAtTheFirstFailure() {
		Verdict verdict = check("""
				- permission: chat.global
				- recipient: [owns: [vip, hat]]
				- broken: false
				""");

		Verdict.Failed failed = assertFailed("chat.requires[1].recipient[0].owns", "owns", verdict);
		assertEquals(Optional.of("owns.missing-products"), failed.key());
		assertEquals(Map.of("products", "vip, hat"), failed.reason().orElseThrow().values());
	}

	@Test
	void aTypeThatThrowsOrFails_IsBroken() {
		Verdict thrown = check("- broken: false");
		Verdict late = check("- broken: true");

		assertEquals("thrown", assertInstanceOf(Verdict.Broken.class, thrown).error().getMessage());
		assertEquals("completed exceptionally", assertInstanceOf(Verdict.Broken.class, late).error().getMessage());
	}

	@Test
	void place_ChecksAtOnce() {
		Place place = place("""
				- permission: chat.global
				- recipient: [permission: chat.receive]
				- nearby: 50
				""");

		assertTrue(check(place).passed());
		assertFailed("chat.requires[0].permission", "permission", check(place("- permission: chat.receive")));
	}

	@Test
	void place_WithATypeThatAnswersLater_CannotBeBound() {
		ConditionException exception = assertThrows(ConditionException.class, () -> place("- recipient: [owns: vip]"));

		assertEquals("chat.requires[0].recipient[0].owns", exception.getPath());
		assertTrue(exception.getMessage().contains("answers later"));
	}

	@Test
	void place_WithATypeThatAnswersLaterInsideANamedList_CannotBeBound() {
		conditions.name("customer", yaml("- not: { owns: vip }"));

		ConditionException exception = assertThrows(ConditionException.class, () -> place("- audience: customer"));

		assertEquals("chat.requires[0].audience[0].not.owns", exception.getPath());
	}

	@Test
	void place_WithATypeThatThrows_IsBroken() {
		Verdict.Broken broken = assertInstanceOf(Verdict.Broken.class, check(place("- faulty:")));

		assertEquals("chat.requires[0].faulty", broken.path());
		assertEquals("thrown at once", broken.error().getMessage());
	}

	@Test
	void place_WhoseTypeIsRegisteredAgainAnsweringLater_DeniesEveryone() {
		ConditionScope scope = conditions.scope("shop");
		scope.register(new Chat.Permission());
		Place place = place("- shop:permission: chat.global");

		assertTrue(check(place).passed());

		scope.close();
		ConditionScope again = conditions.scope("shop");
		again.register(new Later());

		assertInstanceOf(Verdict.Broken.class, check(place));

		again.close();
		conditions.scope("shop").register(new Chat.Permission());
		assertTrue(check(place).passed());
	}

	@Test
	void deferredPlace_TakesTypesThatAnswerAtOnceAndLater() {
		Player customer = new Player("customer", Set.of("chat.global"), 0, Set.of("vip"));
		DeferredPlace place = deferred("""
				- permission: chat.global
				- owns: vip
				""");

		assertTrue(place.check(Situation.of(Chat.SENDER, customer).and(Chat.RECIPIENT, RECIPIENT)).toCompletableFuture().join().passed());
	}

	@Test
	void recording_HoldsUntilThePassedVerdictIsRecorded_KeyedByItsLine() {
		Place place = place("""
				- permission: chat.global
				- once:
				""");

		Verdict.Passed first = assertInstanceOf(Verdict.Passed.class, check(place));
		assertEquals(List.of("chat.requires[1].once"), first.recordings().stream().map(Verdict.Recordable::path).toList());
		assertTrue(check(place).passed());

		first.record();

		assertFailed("chat.requires[1].once", "once", check(place));
		assertTrue(check(place("- permission: chat.global\n- permission: chat.global\n- once:")).passed());
	}

	@Test
	void recording_RecordsNothingWhenALaterLineRefuses_OrInsideANot() {
		assertFailed("chat.requires[1].permission", "permission", check(place("- once:\n- permission: chat.receive")));

		Verdict.Passed passed = assertInstanceOf(Verdict.Passed.class, check(place("- not: { not: { once: } }\n- not: { closed: }")));
		assertEquals(List.of(), passed.recordings());
	}

	@Test
	void recording_InAnAny_RecordsOnlyTheBranchThatHeld() {
		Verdict.Passed passed = assertInstanceOf(Verdict.Passed.class, check(place("""
				- any:
				    - closed:
				    - once:
				    - once:
				""")));

		assertEquals(List.of("chat.requires[0].any[1].once"), passed.recordings().stream().map(Verdict.Recordable::path).toList());
	}

	@Test
	void recording_WorksAtAPlaceThatWaits() {
		Verdict.Passed passed = assertInstanceOf(Verdict.Passed.class, check("- once:\n- recipient: [once:]"));

		passed.record();

		assertEquals(Set.of("sender@chat.requires[0].once", "recipient@chat.requires[1].recipient[0].once"), once.used);
	}

	@Test
	void when_ThatDoesNotHold_SkipsTheLine() {
		for (String line : List.of("closed:", "any: [closed:]", "not: { permission: chat.global }", "recipient: [closed:]")) {
			assertTrue(check("- " + line + "\n  when: { permission: chat.admin }").passed(), line);
			assertTrue(check(place("- " + line + "\n  when: [permission: chat.admin]")).passed(), line);
		}
	}

	@Test
	void when_ThatHolds_LetsTheLineCount_WithItsTexts() {
		String requires = "- closed:\n  when: { permission: chat.global }\n  denied: \"Closed for you.\"";

		assertEquals("Closed for you.", assertFailed("chat.requires[0].closed", "closed", check(requires)).wording().get("denied"));
		assertFailed("chat.requires[0].closed", "closed", check(place(requires)));
	}

	@Test
	void when_TheLinesOfOneGroupEach_OnlyTheirOwnCountsAndRecords() {
		Place place = place("""
				- once:
				  when: { permission: chat.global }
				- once:
				  when: { not: { permission: chat.global } }
				""");

		Verdict.Passed passed = assertInstanceOf(Verdict.Passed.class, check(place));

		assertEquals(List.of("chat.requires[0].once"), passed.recordings().stream().map(Verdict.Recordable::path).toList());
		passed.record();
		assertFailed("chat.requires[0].once", "once", check(place));
	}

	@Test
	void when_RecordsNothingItself() {
		Verdict.Passed passed = assertInstanceOf(Verdict.Passed.class, check(place("- permission: chat.global\n  when: { once: }")));

		assertEquals(List.of(), passed.recordings());
	}

	@Test
	void when_ASkippedLineNeitherSatisfiesAnAnyNorFailsANot() {
		String skipped = "{ permission: chat.global, when: { permission: chat.admin } }";

		for (Verdict verdict : List.of(check("- any: [" + skipped + ", closed:]"), check(place("- any: [" + skipped + ", closed:]"))))
			assertFailed("chat.requires[0].any[1].closed", "closed", verdict);
		for (String requires : List.of("- any: [" + skipped + "]", "- not: " + skipped, "- not: [" + skipped + ", closed:]")) {
			assertTrue(check(requires).passed(), requires);
			assertTrue(check(place(requires)).passed(), requires);
		}
	}

	@Test
	void when_InsideABlock_IsAboutTheBlocksPart() {
		assertFailed("chat.requires[0].recipient[0].closed", "closed", check("- recipient: [{ closed: , when: { permission: chat.receive } }]"));
		assertTrue(check("- recipient: [{ closed: , when: { permission: chat.global } }]").passed());
	}

	@Test
	void when_TakesATypeThatAnswersLater_OnlyAtAPlaceThatWaits() {
		String requires = "- closed:\n  when: { owns: vip }";

		assertTrue(check(requires).passed());
		assertEquals("chat.requires[0].when.owns", assertThrows(ConditionException.class, () -> place(requires)).getPath());
	}

	@Test
	void when_ThatCannotBeBound_NamesItsPath() {
		assertEquals("chat.requires[0].when.verified",
				assertThrows(ConditionException.class, () -> deferred("- closed:\n  when: { verified: true }")).getPath());
		assertEquals("chat.requires[0].when",
				assertThrows(ConditionException.class, () -> deferred("- closed:\n  when: vip")).getPath());
		assertEquals("chat.requires[0]",
				assertThrows(ConditionException.class, () -> deferred("- when: { permission: chat.global }")).getPath());
	}

	@Test
	void when_ThatIsBroken_BreaksTheLine() {
		assertEquals("chat.requires[0].when.faulty",
				assertInstanceOf(Verdict.Broken.class, check(place("- permission: chat.global\n  when: { faulty: }"))).path());
		assertEquals("chat.requires[0].when.broken",
				assertInstanceOf(Verdict.Broken.class, check("- permission: chat.global\n  when: { broken: true }")).path());
	}

	@Test
	void when_ListsItsConditionsWithTheLines() {
		assertEquals(List.of(Map.entry("chat.requires[0].closed", "closed"), Map.entry("chat.requires[0].when.permission", "permission")),
				List.copyOf(deferred("- closed:\n  when: { permission: chat.global }").conditions().entrySet()));
	}

	@Test
	void when_IsNoNameForATypeOrAPart() {
		assertThrows(IllegalArgumentException.class, () -> conditions.register(new Named("when")));
		assertThrows(ConditionException.class, () ->
				conditions.deferredPlace("chat.requires", yaml("[]"), me.whereareiam.conditia.model.Part.of("when", Player.class)));
	}

	@Test
	void namedList_ReportsTheConditionInsideThatFailed_AndFollowsTheBlock() {
		conditions.name("customer", yaml("- owns: vip"));

		Verdict verdict = check("- recipient: [audience: customer]");

		Verdict.Failed failed = assertFailed("chat.requires[0].recipient[0].audience[0].owns", "owns", verdict);
		assertEquals(Optional.of("owns.missing-products"), failed.key());
		assertEquals(List.of(Chat.RECIPIENT), failed.parts());
	}

	@Test
	void failed_NamesThePartsTheConditionWasAbout() {
		Verdict.Failed single = assertFailed("chat.requires[0].recipient[0].permission", "permission", check("- recipient: [permission: chat.global]"));
		Verdict.Failed pair = assertFailed("chat.requires[0].nearby", "nearby", check("- nearby: 10"));
		Verdict.Failed plain = assertFailed("chat.requires[0].closed", "closed", check("- closed:"));

		assertTrue(single.about(Chat.RECIPIENT));
		assertFalse(single.about(Chat.SENDER));
		assertEquals(List.of(Chat.SENDER, Chat.RECIPIENT), pair.parts());
		assertEquals(List.of(), plain.parts());
	}

	@Test
	void failedAny_NamesThePartsOfItsConditions() {
		Verdict verdict = check("""
				- any:
				    - recipient: [permission: chat.admin]
				    - closed:
				""");

		assertEquals(List.of(Chat.RECIPIENT), assertFailed("chat.requires[0].any", "any", verdict).parts());
	}

	@Test
	void namedList_ThatRefersToItself_CannotBeBound() {
		conditions.name("loop", yaml("- audience: loop"));

		ConditionException exception = assertThrows(ConditionException.class, () -> deferred("- audience: loop"));

		assertEquals("chat.requires[0].audience[0].audience", exception.getPath());
	}

	@Test
	void place_WithAnUnknownType_CannotBeBound() {
		ConditionException exception = assertThrows(ConditionException.class, () -> deferred("- recipient: [verified: true]"));

		assertEquals("chat.requires[0].recipient[0].verified", exception.getPath());
	}

	@Test
	void place_WithUnreadableSettings_CannotBeBound() {
		ConditionException exception = assertThrows(ConditionException.class, () -> deferred("- nearby: far"));

		assertEquals("chat.requires[0].nearby", exception.getPath());
	}

	@Test
	void place_WhereSeveralPartsFit_AsksForOf() {
		ConditionException exception = assertThrows(ConditionException.class, () ->
				conditions.deferredPlace("chat.requires", yaml("- permission: chat.global"), Chat.MESSAGE, Chat.SENDER, Chat.RECIPIENT));

		assertTrue(exception.getMessage().contains("`of`"));
	}

	@Test
	void place_WithAPartNamedLikeAType_CannotBeBound() {
		assertThrows(ConditionException.class, () ->
				conditions.deferredPlace("chat.requires", yaml("[]"), me.whereareiam.conditia.model.Part.of("owns", Player.class)));
	}

	@Test
	void scope_RegistersWithItsPrefix_AndItsPlacesDenyAfterItCloses() {
		ConditionScope scope = conditions.scope("shop");
		scope.register(new Chat.Owns());
		DeferredPlace place = deferred("- shop:owns: []");

		assertTrue(check(place).passed());

		scope.close();
		assertInstanceOf(Verdict.Broken.class, check(place));

		conditions.scope("shop").register(new Chat.Owns());
		assertTrue(check(place).passed());
	}

	@Test
	void scope_OfAnOwnerOpenAlready_IsRefused() {
		conditions.scope("shop");

		assertThrows(IllegalStateException.class, () -> conditions.scope("shop"));
	}

	@Test
	void check_OfASituationWithoutAPart_IsRefused() {
		DeferredPlace place = deferred("[]");

		assertThrows(IllegalArgumentException.class, () -> place.check(Situation.of(Chat.SENDER, SENDER)));
	}

	@Test
	void closedPlace_IsNoLongerBoundAgain() {
		ConditionScope scope = conditions.scope("shop");
		scope.register(new Chat.Owns());
		DeferredPlace place = deferred("- shop:owns: []");

		place.close();
		scope.close();

		assertTrue(check(place).passed());
	}

	@Test
	void wording_OfTheConditionsLine_IsReportedWithItsFailure() {
		Verdict verdict = check("""
				- permission: chat.receive
				  denied: "You may not receive."
				""");

		assertEquals(Optional.of("You may not receive."), assertFailed("chat.requires[0].permission", "permission", verdict).wording("denied"));
	}

	@Test
	void wording_OfTheNearestLineAround_IsReportedForAFailureInside_WordByWord() {
		Verdict verdict = check("""
				- recipient:
				    - permission: chat.receive
				    - permission: chat.admin
				      denied: "{recipient} is no admin."
				  denied: "{recipient} is refused."
				  hint: "Pick an admin."
				""");

		Verdict.Failed failed = assertFailed("chat.requires[0].recipient[1].permission", "permission", verdict);
		assertEquals(Optional.of("{recipient} is no admin."), failed.wording("denied"));
		assertEquals(Optional.of("Pick an admin."), failed.wording("hint"));
	}

	@Test
	void wording_OfAnAny_IsReportedWithItsFailure() {
		Verdict verdict = check("""
				- any: [permission: chat.admin, permission: chat.mod]
				  denied: "Staff only."
				""");

		assertEquals(Optional.of("Staff only."), assertFailed("chat.requires[0].any", "any", verdict).wording("denied"));
	}

	@Test
	void wording_OfAConditionInsideANot_IsNotReportedForTheNotsFailure() {
		Verdict verdict = check("- not: { permission: chat.global, denied: \"No global.\" }");

		assertEquals(Map.of(), assertFailed("chat.requires[0].not.permission", "permission", verdict).wording());
	}

	@Test
	void failure_OfLinesWithoutTexts_HasNoWording() {
		assertEquals(Map.of(), assertFailed("chat.requires[0].permission", "permission", check("- permission: chat.receive")).wording());
	}

	@Test
	void place_ListsTheTextsOfItsLines_ByTheirPaths() {
		DeferredPlace place = deferred("""
				- permission: chat.global
				  denied: "No global."
				- recipient:
				    - permission: chat.receive
				      hint: "Ask for chat.receive."
				""");

		assertEquals(List.of(Map.entry("chat.requires[0].denied", "No global."), Map.entry("chat.requires[1].recipient[0].hint", "Ask for chat.receive.")),
				List.copyOf(place.wording().entrySet()));
	}

	@Test
	void place_ListsTheConditionsItChecks_ByTheirPaths_ThroughNamedLists() {
		conditions.name("staff", yaml("- permission: chat.mod"));
		DeferredPlace place = deferred("""
				- not: { any: [permission: chat.admin, audience: staff] }
				- recipient:
				    - nearby: 10
				      denied: "Too far."
				""");

		assertEquals(List.of(Map.entry("chat.requires[0].not.any[0].permission", "permission"),
						Map.entry("chat.requires[0].not.any[1].audience[0].permission", "permission"),
						Map.entry("chat.requires[1].recipient[0].nearby", "nearby")),
				List.copyOf(place.conditions().entrySet()));
	}

	@Test
	void place_ThatCannotBeBound_ListsNoConditions() {
		conditions.name("staff", yaml("- permission: chat.mod"));
		DeferredPlace place = deferred("- audience: staff");
		conditions.forget("staff");

		assertEquals(Map.of(), place.conditions());
	}

	@Test
	void wording_ThatIsNoText_CannotBeBound() {
		ConditionException exception = assertThrows(ConditionException.class, () -> deferred("- permission: chat.global\n  denied: [a, b]"));

		assertEquals("chat.requires[0].denied", exception.getPath());
	}

	@Test
	void line_WithTwoConditions_CannotBeBound() {
		ConditionException exception = assertThrows(ConditionException.class, () -> deferred("- permission: chat.global\n  nearby: 10"));

		assertEquals("chat.requires[0]", exception.getPath());
	}

	@Test
	void line_WithAWordTheHostDidNotDeclare_CannotBeBound() {
		ConditionException exception = assertThrows(ConditionException.class, () -> deferred("- permission: chat.global\n  granted: \"Hi.\""));

		assertEquals("chat.requires[0]", exception.getPath());
	}

	@Test
	void type_OrPart_NamedLikeAHostsWord_IsRefused() {
		assertThrows(IllegalArgumentException.class, () -> conditions.register(new Named("denied")));
		assertThrows(ConditionException.class, () ->
				conditions.deferredPlace("chat.requires", yaml("[]"), me.whereareiam.conditia.model.Part.of("hint", Player.class)));
	}

	private Verdict check(String requires) {
		return check(deferred(requires));
	}

	private DeferredPlace deferred(String requires) {
		return conditions.deferredPlace("chat.requires", yaml(requires), Chat.SENDER, Chat.RECIPIENT);
	}

	private Place place(String requires) {
		return conditions.place("chat.requires", yaml(requires), Chat.SENDER, Chat.RECIPIENT);
	}

	private static Verdict check(Place place) {
		return place.check(Situation.of(Chat.SENDER, SENDER).and(Chat.RECIPIENT, RECIPIENT));
	}

	private static Verdict check(DeferredPlace place) {
		return place.check(Situation.of(Chat.SENDER, SENDER).and(Chat.RECIPIENT, RECIPIENT)).toCompletableFuture().join();
	}

	private static Verdict.Failed assertFailed(String path, String condition, Verdict verdict) {
		Verdict.Failed failed = assertInstanceOf(Verdict.Failed.class, verdict);
		assertEquals(path, failed.path());
		assertEquals(condition, failed.condition());

		return failed;
	}

	// A permission type that answers later, registered under the name an immediate one had.
	private static final class Later implements ConditionType.Deferred.Single<Player, Chat.Permission.Settings> {
		public @NotNull String name() {
			return "permission";
		}

		public @NotNull Class<Player> subject() {
			return Player.class;
		}

		public @NotNull Class<Chat.Permission.Settings> settings() {
			return Chat.Permission.Settings.class;
		}

		public @NotNull CompletionStage<Outcome> holds(@NotNull Player player, Chat.Permission.@NotNull Settings settings) {
			return Outcome.pass().completed();
		}
	}

	// A type that holds always, under a chosen name.
	private record Named(String name) implements ConditionType.Plain<me.whereareiam.conditia.model.NoSettings> {
		public @NotNull Class<me.whereareiam.conditia.model.NoSettings> settings() {
			return me.whereareiam.conditia.model.NoSettings.class;
		}

		public @NotNull Outcome holds(me.whereareiam.conditia.model.@NotNull NoSettings settings) {
			return Outcome.pass();
		}
	}
}
