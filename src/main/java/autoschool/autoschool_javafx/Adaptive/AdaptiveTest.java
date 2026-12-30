package autoschool.autoschool_javafx.Adaptive;

import java.util.List;
import java.util.Map;

/**
 * Згенерований тест, який проходить студент. У базу потрапляє лише після завершення.
 *
 * @param diagnostic діагностичний тест; інакше адаптивний
 * @param params     набір параметрів, з яким тест згенеровано
 * @param content    вміст питань тесту; ключ - id питання
 * @param topicNames назви тем тесту; ключ - id теми
 */
record AdaptiveTest(int studentId, boolean diagnostic, AdaptiveParams params,
                    List<SelectedQuestion> questions, Map<Integer, QuestionContent> content,
                    Map<Integer, String> topicNames) {

    /** Чи правильний обраний варіант; питання без відповіді (null) вважається неправильним. */
    boolean isCorrect(int questionId, Answer answer) {
        return answer != null && content.get(questionId).options().stream()
                .anyMatch(option -> option.id() == answer.optionId() && option.correct());
    }
}
