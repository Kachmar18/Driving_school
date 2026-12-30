package autoschool.autoschool_javafx.Adaptive;

import autoschool.autoschool_javafx.Adaptive.QuestionContent.Option;
import autoschool.autoschool_javafx.Adaptive.SelectedQuestion.Source;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestSessionTest {

    private long now = 1_000;
    private final TestSession session = new TestSession(test(3), () -> now);

    @Test
    void startsFromFirstQuestionWithoutAnswers() {
        assertEquals(0, session.index());
        assertTrue(session.isFirst());
        assertFalse(session.isLast());
        assertEquals(101, session.current().questionId());
        assertNull(session.selectedOption());
        assertEquals(3, session.unansweredCount());
        assertTrue(session.answers().isEmpty());
    }

    @Test
    void selectionIsKeptWhenReturningToQuestion() {
        session.select(11);
        session.goTo(1);
        assertNull(session.selectedOption());
        session.goTo(0);

        assertEquals(11, session.selectedOption());
        session.select(12);
        assertEquals(12, session.answers().get(0).optionId());
        assertEquals(1, session.answers().size());
    }

    @Test
    void timeIsCountedPerQuestionAndAddedOnReturn() {
        session.select(11);
        now += 500;
        session.goTo(1);
        session.select(21);
        now += 2_000;
        session.goTo(0);
        now += 300;

        // Поточне питання ще відкрите, але його час уже враховано
        assertEquals(List.of(new Answer(101, 11, 800), new Answer(102, 21, 2_000)), session.answers());
    }

    @Test
    void pausedTimeIsNotCounted() {
        session.select(11);
        now += 100;
        session.pause();
        now += 10_000;
        session.pause();
        assertEquals(100, session.answers().get(0).timeMs());

        session.resume();
        now += 50;
        assertEquals(150, session.answers().get(0).timeMs());
    }

    @Test
    void unansweredQuestionsAreFound() {
        session.select(11);
        session.goTo(2);
        assertTrue(session.isLast());
        session.select(31);

        assertEquals(1, session.unansweredCount());
        assertEquals(1, session.firstUnanswered());

        session.goTo(1);
        session.select(21);
        assertEquals(0, session.unansweredCount());
        assertEquals(-1, session.firstUnanswered());
    }

    @Test
    void cannotLeaveTestBounds() {
        assertThrows(IndexOutOfBoundsException.class, () -> session.goTo(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> session.goTo(3));
        assertEquals(0, session.index());
    }

    /** Питання 101, 102, ... з варіантами 11 і 12, 21 і 22, ... */
    private static AdaptiveTest test(int size) {
        List<SelectedQuestion> questions = new ArrayList<>();
        Map<Integer, QuestionContent> content = new HashMap<>();
        for (int i = 1; i <= size; i++) {
            int id = 100 + i;
            questions.add(new SelectedQuestion(
                    new Candidate(id, 1, 1, 0.5, 0.4, 0.5, true, false, false), i, Source.DIAGNOSTIC));
            content.put(id, new QuestionContent(id, "Питання " + i, null,
                    List.of(new Option(i * 10 + 1, "Так", true), new Option(i * 10 + 2, "Ні", false))));
        }
        return new AdaptiveTest(1, true, null, questions, content, Map.of(1, "Тема"));
    }
}
