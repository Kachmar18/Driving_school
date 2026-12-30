package autoschool.autoschool_javafx.Adaptive;

import java.util.List;
import java.util.Set;

/**
 * Результат збереженого тесту.
 *
 * @param testId          `id_текстування`
 * @param recommendations поради для тем цього тесту, спершу найслабші
 */
record TestResult(int testId, int correctCount, int questionCount, List<Recommendation> recommendations) {

    record Recommendation(int topicId, double mastery, Set<KnowledgeProfile.Reason> reasons) {
    }
}
