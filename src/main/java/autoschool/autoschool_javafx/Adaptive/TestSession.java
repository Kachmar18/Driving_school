package autoschool.autoschool_javafx.Adaptive;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/** Проходження тесту: поточне питання, обрані варіанти й час на кожному питанні. Без інтерфейсу. */
final class TestSession {

    private final AdaptiveTest test;
    private final LongSupplier clockMs;
    private final Integer[] selectedOptions;
    private final long[] timeMs;

    private int index;
    private boolean running;
    private long startedAt;

    /** @param clockMs поточний час у мілісекундах; важлива лише різниця між викликами */
    TestSession(AdaptiveTest test, LongSupplier clockMs) {
        this.test = test;
        this.clockMs = clockMs;
        this.selectedOptions = new Integer[test.questions().size()];
        this.timeMs = new long[test.questions().size()];
        resume();
    }

    /** Номер поточного питання, з 0. */
    int index() {
        return index;
    }

    int size() {
        return selectedOptions.length;
    }

    boolean isFirst() {
        return index == 0;
    }

    boolean isLast() {
        return index == size() - 1;
    }

    QuestionContent current() {
        return test.content().get(questionId(index));
    }

    /** Обраний варіант поточного питання або null. */
    Integer selectedOption() {
        return selectedOptions[index];
    }

    void select(int optionId) {
        selectedOptions[index] = optionId;
    }

    /** Переходить до іншого питання; далі час додається вже йому. */
    void goTo(int newIndex) {
        if (newIndex < 0 || newIndex >= size()) {
            throw new IndexOutOfBoundsException(newIndex);
        }
        pause();
        index = newIndex;
        resume();
    }

    /** Зупиняє час, поки на екрані діалог або тест зберігається. */
    void pause() {
        if (running) {
            timeMs[index] += clockMs.getAsLong() - startedAt;
            running = false;
        }
    }

    void resume() {
        if (!running) {
            startedAt = clockMs.getAsLong();
            running = true;
        }
    }

    int unansweredCount() {
        int count = 0;
        for (Integer option : selectedOptions) {
            if (option == null) {
                count++;
            }
        }
        return count;
    }

    /** Номер першого питання без відповіді, з 0, або -1. */
    int firstUnanswered() {
        for (int i = 0; i < size(); i++) {
            if (selectedOptions[i] == null) {
                return i;
            }
        }
        return -1;
    }

    /** Відповіді для збереження; питань без відповіді тут немає. */
    List<Answer> answers() {
        List<Answer> answers = new ArrayList<>();
        for (int i = 0; i < size(); i++) {
            if (selectedOptions[i] != null) {
                long current = running && i == index ? clockMs.getAsLong() - startedAt : 0;
                answers.add(new Answer(questionId(i), selectedOptions[i], timeMs[i] + current));
            }
        }
        return answers;
    }

    private int questionId(int i) {
        return test.questions().get(i).question().questionId();
    }
}
