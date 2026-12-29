package autoschool.autoschool_javafx.Adaptive;

import autoschool.autoschool_javafx.Adaptive.KnowledgeProfile.Reason;
import autoschool.autoschool_javafx.Adaptive.KnowledgeProfile.TopicState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnowledgeProfileTest {

    private static final int TOPIC = 8;

    private final KnowledgeProfile profile =
            new KnowledgeProfile(new AdaptiveParams(1, 20, 0.8, 3, 0.7, 0.7, 0.5, 2));

    // ---------- M ----------

    @Test
    void diagnosticMasteryIsShareOfCorrectAnswers() {
        TopicState after = profile.afterTest(unrated(), List.of(question(1), question(2)), Set.of(1), true);

        assertEquals(0.5, after.mastery());
        assertTrue(after.rated());
    }

    @Test
    void adaptiveTestBlendsPreviousMasteryWithResult() {
        TopicState after = profile.afterTest(rated(0.6, 0, false), List.of(question(1), question(2)), Set.of(1), false);

        assertEquals(0.57, after.mastery()); // 0.7 * 0.6 + 0.3 * 0.5
    }

    @Test
    void topicFirstRatedAfterDiagnosticStartsFromInitialMastery() {
        TopicState correct = profile.afterTest(unrated(), List.of(question(1)), Set.of(1), false);
        TopicState wrong = profile.afterTest(unrated(), List.of(question(1)), Set.of(), false);

        assertEquals(0.65, correct.mastery()); // 0.7 * 0.5 + 0.3
        assertEquals(0.35, wrong.mastery());   // 0.7 * 0.5
    }

    @Test
    void masteryIsRoundedAsInDatabaseBeforeComparingWithThreshold() {
        // 0.7 * 0.5714 + 0.3 = 0.69998, у базі це 0.7000
        TopicState after = profile.afterTest(rated(0.5714, 3, true), List.of(question(1)), Set.of(1), false);

        assertEquals(0.7, after.mastery());
        assertEquals(0, after.repeatedErrors());
        assertTrue(profile.recommend(after).isEmpty());
    }

    @Test
    void topicThatWasNotInTestDoesNotChange() {
        TopicState before = rated(0.4, 1, true);

        assertSame(before, profile.afterTest(before, List.of(), Set.of(), false));
    }

    @Test
    void questionFromAnotherTopicIsRejected() {
        Candidate foreign = new Candidate(1, TOPIC + 1, 1, 0.5, 0.4, 0.5, true, false, false);

        assertThrows(IllegalArgumentException.class,
                () -> profile.afterTest(unrated(), List.of(foreign), Set.of(), false));
    }

    // ---------- Повторні помилки ----------

    @Test
    void errorsWithinFirstTestAreNotRepeated() {
        TopicState after = profile.afterTest(unrated(), List.of(question(1), question(2)), Set.of(), true);

        assertEquals(0, after.repeatedErrors());
        assertTrue(after.hadErrors());
    }

    @Test
    void everyErrorCountsWhenTopicHadErrorsBefore() {
        TopicState after = profile.afterTest(rated(0.5, 1, true),
                List.of(question(1), question(2), question(3)), Set.of(3), false);

        assertEquals(3, after.repeatedErrors());
    }

    @Test
    void repeatedErrorNeedsWrongAnswerAndEarlierErrors() {
        assertTrue(profile.isRepeatedError(rated(0.5, 0, true), false));
        assertFalse(profile.isRepeatedError(rated(0.5, 0, true), true));
        assertFalse(profile.isRepeatedError(rated(0.5, 0, false), false));
    }

    @Test
    void counterResetsWhenTopicIsMasteredEvenWithAnError() {
        TopicState after = profile.afterTest(rated(0.95, 2, true),
                List.of(question(1), question(2)), Set.of(1), false);

        assertEquals(0.815, after.mastery());
        assertEquals(0, after.repeatedErrors());
    }

    @Test
    void errorAfterResetIsStillRepeated() {
        TopicState mastered = profile.afterTest(rated(0.65, 2, true), List.of(question(1)), Set.of(1), false);
        assertEquals(0, mastered.repeatedErrors());

        TopicState after = profile.afterTest(mastered, List.of(question(2)), Set.of(), false);
        assertEquals(1, after.repeatedErrors());
    }

    // ---------- Критичні помилки ----------

    @Test
    void criticalErrorOpensAndIsClearedOnlyByThatQuestion() {
        TopicState failed = profile.afterTest(rated(0.9, 0, false), List.of(critical(1)), Set.of(), false);
        assertEquals(Set.of(1), failed.openCriticalQuestions());

        TopicState other = profile.afterTest(failed, List.of(critical(2)), Set.of(2), false);
        assertEquals(Set.of(1), other.openCriticalQuestions());

        TopicState cleared = profile.afterTest(other, List.of(critical(1)), Set.of(1), false);
        assertTrue(cleared.openCriticalQuestions().isEmpty());
    }

    @Test
    void ordinaryErrorIsNotCritical() {
        TopicState after = profile.afterTest(rated(0.9, 0, false), List.of(question(1)), Set.of(), false);

        assertTrue(after.openCriticalQuestions().isEmpty());
    }

    // ---------- Рекомендації ----------

    @Test
    void lowMasteryIsRecommendedOnlyBelowThreshold() {
        assertEquals(Set.of(Reason.LOW_MASTERY), profile.recommend(rated(0.6999, 0, false)));
        assertTrue(profile.recommend(rated(0.7, 0, false)).isEmpty());
    }

    @Test
    void repeatedErrorsAreRecommendedFromTwo() {
        assertTrue(profile.recommend(rated(0.9, 1, true)).isEmpty());
        assertEquals(Set.of(Reason.REPEATED_ERRORS), profile.recommend(rated(0.9, 2, true)));
    }

    @Test
    void openCriticalErrorIsRecommendedEvenForMasteredTopic() {
        TopicState state = new TopicState(TOPIC, 0.9, true, 0, true, Set.of(1));

        assertEquals(Set.of(Reason.CRITICAL_ERRORS), profile.recommend(state));
    }

    @Test
    void allReasonsAreReportedTogether() {
        TopicState state = new TopicState(TOPIC, 0.3, true, 2, true, Set.of(1));

        assertEquals(Set.of(Reason.values()), profile.recommend(state));
    }

    @Test
    void unratedTopicIsNotRecommended() {
        assertTrue(profile.recommend(unrated()).isEmpty());
    }

    // ---------- Допоміжне ----------

    private static TopicState unrated() {
        return new TopicState(TOPIC, 0.5, false, 0, false, Set.of());
    }

    private static TopicState rated(double mastery, int repeatedErrors, boolean hadErrors) {
        return new TopicState(TOPIC, mastery, true, repeatedErrors, hadErrors, Set.of());
    }

    private static Candidate question(int id) {
        return new Candidate(id, TOPIC, 1, 0.5, 0.4, 0.5, true, false, false);
    }

    private static Candidate critical(int id) {
        return new Candidate(id, TOPIC, 1, 0.5, 1.0, 0.5, true, true, false);
    }
}
