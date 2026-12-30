package autoschool.autoschool_javafx.Adaptive;

import java.util.List;
import java.util.Set;

/**
 * Результат збереженого тесту.
 *
 * @param testId `id_текстування`
 * @param topics усі теми цього тесту, спершу найслабші
 */
record TestResult(int testId, int correctCount, int questionCount, List<TopicResult> topics) {

    /**
     * Тема після тесту.
     *
     * @param mastery нове M
     * @param reasons чому тему варто повторити; порожня множина - поради немає
     */
    record TopicResult(int topicId, String topicName, int askedCount, int correctCount, double mastery,
                       Set<KnowledgeProfile.Reason> reasons) {
    }
}
