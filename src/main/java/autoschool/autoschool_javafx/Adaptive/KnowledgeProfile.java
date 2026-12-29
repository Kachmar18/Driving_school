package autoschool.autoschool_javafx.Adaptive;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Оновлення профілю знань після тесту і рекомендації: формули (2), (3), (12) статті.
 * Лише розрахунок: читає і зберігає профіль інший клас.
 */
final class KnowledgeProfile {

    /**
     * Стан теми студента до або після тесту.
     *
     * @param mastery               M; для теми без оцінки не використовується
     * @param rated                 тема вже має оцінку
     * @param repeatedErrors        E, лічильник повторних помилок
     * @param hadErrors             студент хоч раз помилявся в цій темі
     * @param openCriticalQuestions критичні питання з незнятою помилкою; їх кількість - це K
     */
    record TopicState(int topicId, double mastery, boolean rated, int repeatedErrors,
                      boolean hadErrors, Set<Integer> openCriticalQuestions) {

        TopicState {
            openCriticalQuestions = Set.copyOf(openCriticalQuestions);
        }
    }

    /** Умови формули (12); у `рекомендація`.`Причини` зберігаються українською. */
    enum Reason {
        /** `низька_майстерність` */
        LOW_MASTERY,
        /** `повторні_помилки` */
        REPEATED_ERRORS,
        /** `критичні_помилки` */
        CRITICAL_ERRORS
    }

    private final AdaptiveParams params;

    KnowledgeProfile(AdaptiveParams params) {
        this.params = params;
    }

    /**
     * Новий стан теми після тесту.
     *
     * @param asked      питання цієї теми, які були в тесті; якщо їх не було, стан не змінюється
     * @param correctIds id питань із правильною відповіддю; питання без відповіді вважається неправильним
     */
    TopicState afterTest(TopicState before, List<Candidate> asked, Set<Integer> correctIds, boolean diagnostic) {
        if (asked.isEmpty()) {
            return before;
        }

        int correctCount = 0;
        int repeatedErrors = before.repeatedErrors();
        Set<Integer> openCritical = new HashSet<>(before.openCriticalQuestions());

        for (Candidate question : asked) {
            if (question.topicId() != before.topicId()) {
                throw new IllegalArgumentException("Питання " + question.questionId()
                        + " не належить до теми " + before.topicId());
            }

            boolean correct = correctIds.contains(question.questionId());
            if (correct) {
                correctCount++;
                openCritical.remove(question.questionId());
            } else if (question.critical()) {
                openCritical.add(question.questionId());
            }
            if (isRepeatedError(before, correct)) {
                repeatedErrors++;
            }
        }

        double share = (double) correctCount / asked.size();
        double mastery = round(diagnostic ? share : updatedMastery(before, share));
        if (mastery >= params.threshold()) {
            repeatedErrors = 0;
        }

        boolean hadErrors = before.hadErrors() || correctCount < asked.size();
        return new TopicState(before.topicId(), mastery, true, repeatedErrors, hadErrors, openCritical);
    }

    /** Помилка повторна, якщо студент уже помилявся в цій темі в попередніх тестах. */
    boolean isRepeatedError(TopicState before, boolean correct) {
        return !correct && before.hadErrors();
    }

    /** Чому тему варто повторити, формула (12). Порожня множина - рекомендації немає. */
    Set<Reason> recommend(TopicState state) {
        Set<Reason> reasons = EnumSet.noneOf(Reason.class);
        if (!state.rated()) {
            return reasons;
        }
        if (state.mastery() < params.threshold()) {
            reasons.add(Reason.LOW_MASTERY);
        }
        if (state.repeatedErrors() >= params.minRepeatedErrors()) {
            reasons.add(Reason.REPEATED_ERRORS);
        }
        if (!state.openCriticalQuestions().isEmpty()) {
            reasons.add(Reason.CRITICAL_ERRORS);
        }
        return reasons;
    }

    /** Формула (3): M = λ·M + (1 - λ)·A. */
    private double updatedMastery(TopicState before, double share) {
        double previous = before.rated() ? before.mastery() : params.initialMastery();
        return params.lambda() * previous + (1 - params.lambda()) * share;
    }

    /** До 4 знаків, як у колонці `Майстерність`: інакше код і база могли б по-різному порівняти M з порогом. */
    private static double round(double mastery) {
        return Math.round(mastery * 10_000) / 10_000.0;
    }
}
