package autoschool.autoschool_javafx.Adaptive;

import autoschool.autoschool_javafx.Adaptive.SelectedQuestion.Source;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestGeneratorTest {

    private static final AdaptiveParams PARAMS = new AdaptiveParams(1, 20, 0.8, 3, 0.7, 0.7, 0.5, 2);

    private static final int BLOCKS = 10;
    private static final int SINGLE_TOPIC_BLOCK = 7;
    private static final int RUNS = 200;

    @Test
    void diagnosticMeetsAllConditionsOnEveryRun() {
        List<Candidate> bank = bank();

        for (int seed = 0; seed < RUNS; seed++) {
            List<Candidate> test = questions(new TestGenerator(new Random(seed)).diagnostic(bank));

            assertEquals(20, test.stream().distinct().count(), "повтор питання, seed " + seed);
            assertEquals(5, test.stream().filter(q -> q.difficulty() < 0.4).count(), "легкі, seed " + seed);
            assertEquals(3, test.stream().filter(q -> q.difficulty() >= 0.6).count(), "складні, seed " + seed);
            assertEquals(20, test.size());
            long critical = test.stream().filter(Candidate::critical).count();
            assertTrue(critical >= 3 && critical <= 5, "критичних " + critical + ", seed " + seed);
        }
    }

    @Test
    void diagnosticTakesTwoQuestionsPerBlockFromDifferentTopics() {
        List<Candidate> bank = bank();

        for (int seed = 0; seed < RUNS; seed++) {
            Map<Integer, List<Candidate>> byBlock = questions(new TestGenerator(new Random(seed)).diagnostic(bank))
                    .stream().collect(Collectors.groupingBy(Candidate::blockId));

            assertEquals(BLOCKS, byBlock.size());
            byBlock.forEach((block, pair) -> {
                assertEquals(2, pair.size());
                long topics = pair.stream().map(Candidate::topicId).distinct().count();
                assertEquals(block == SINGLE_TOPIC_BLOCK ? 1 : 2, topics, "блок " + block);
            });
        }
    }

    @Test
    void diagnosticIsNumberedAndMarkedAsDiagnostic() {
        List<SelectedQuestion> test = new TestGenerator(new Random(1)).diagnostic(bank());

        assertEquals(IntStream.rangeClosed(1, 20).boxed().toList(),
                test.stream().map(SelectedQuestion::order).toList());
        assertTrue(test.stream().allMatch(q -> q.source() == Source.DIAGNOSTIC));
    }

    @Test
    void diagnosticFallsBackToClosestSet() {
        // Складних питань немає взагалі, а в блоці 1 є рівно по одному критичному в кожній з двох тем
        List<Candidate> bank = new ArrayList<>();
        for (int block = 1; block <= BLOCKS; block++) {
            for (int i = 0; i < 6; i++) {
                boolean critical = block == 1 && i < 2;
                bank.add(candidate(bank.size() + 1, block * 10 + i % 2, block, i < 2 ? 0.3 : 0.5, critical));
            }
        }

        List<Candidate> test = questions(new TestGenerator(new Random(1)).diagnostic(bank));

        assertEquals(20, test.size());
        // Найкраще можливе: 3 складні замінено (відхилення 6), критичних 2 замість 3 (ще 1)
        assertEquals(7, TestGenerator.diagnosticDeviation(test));
    }

    @Test
    void diagnosticIsShorterWhenBlockHasTooFewQuestions() {
        List<Candidate> bank = List.of(
                candidate(1, 11, 1, 0.5, false),
                candidate(2, 21, 2, 0.5, false), candidate(3, 22, 2, 0.5, false), candidate(4, 23, 2, 0.5, false));

        assertEquals(3, new TestGenerator(new Random(1)).diagnostic(bank).size());
        assertTrue(new TestGenerator(new Random(1)).diagnostic(List.of()).isEmpty());
    }

    // ---------- Адаптивний тест ----------

    @Test
    void adaptiveMeetsAllLimitsOnEveryRun() {
        for (int seed = 0; seed < RUNS; seed++) {
            Random random = new Random(seed);
            // Блоки 1-6 слабкі, 7-10 засвоєні; кожне п'яте питання нещодавнє
            List<Candidate> bank = bank().stream().map(q -> new Candidate(q.questionId(), q.topicId(), q.blockId(),
                    q.difficulty(), q.criticality(), random.nextInt(100) / 100.0,
                    q.blockId() <= 6, q.critical(), q.questionId() % 5 == 0)).toList();

            List<SelectedQuestion> selected = new TestGenerator(random).adaptive(bank, PARAMS);
            List<Candidate> test = questions(selected);

            assertEquals(20, test.stream().distinct().count(), "повтор питання, seed " + seed);
            assertEquals(20, test.size());
            assertEquals(16, test.stream().filter(Candidate::weakTopic).count(), "слабкі, seed " + seed);
            assertTrue(maxCount(test, Candidate::topicId) <= 3, "ліміт теми, seed " + seed);
            assertTrue(maxCount(test, TestGeneratorTest::level) <= 14, "складність, seed " + seed);
            assertTrue(test.stream().noneMatch(Candidate::recent), "нещодавні, seed " + seed);
            long critical = test.stream().filter(Candidate::critical).count();
            assertTrue(critical >= 3 && critical <= 5, "критичних " + critical + ", seed " + seed);
            assertEquals(IntStream.rangeClosed(1, 20).boxed().toList(),
                    selected.stream().map(SelectedQuestion::order).toList());
            assertTrue(selected.stream().allMatch(q ->
                    q.source() == (q.question().weakTopic() ? Source.WEAK : Source.RETENTION)));
        }
    }

    @Test
    void adaptiveTakesHighestPriorityFirst() {
        // Кожне питання у своїй темі, тому обмежує лише частка 16/4: id 1-40 слабкі, 41-60 засвоєні
        List<Candidate> bank = new ArrayList<>();
        for (int id = 1; id <= 60; id++) {
            bank.add(question(id, id, mixed(id), 1 - id / 100.0, id <= 40, false, false));
        }

        Set<Integer> expected = IntStream.concat(IntStream.rangeClosed(1, 16), IntStream.rangeClosed(41, 44))
                .boxed().collect(Collectors.toSet());
        assertEquals(expected, ids(adaptive(bank, 1)));
    }

    @Test
    void adaptiveChoosesRandomlyAmongEqualPriorities() {
        List<Candidate> bank = new ArrayList<>();
        for (int id = 1; id <= 100; id++) {
            bank.add(question(id, id, mixed(id), 0.5, id <= 80, false, false));
        }

        long different = IntStream.range(0, 20).mapToObj(seed -> ids(adaptive(bank, seed))).distinct().count();
        assertEquals(20, different);
    }

    @Test
    void adaptiveTakesThreeCriticalStartingFromWeakTopics() {
        // Критичні мають найнижчий P: 2 у слабких темах (id 101, 102), 5 у засвоєних (id 201-205)
        List<Candidate> bank = plainBank(60, 40);
        bank.add(question(101, 101, 0.5, 0.1, true, true, false));
        bank.add(question(102, 102, 0.5, 0.1, true, true, false));
        for (int id = 201; id <= 205; id++) {
            bank.add(question(id, id, 0.5, 0.2, false, true, false));
        }

        List<Candidate> test = adaptive(bank, 1);

        assertEquals(3, test.stream().filter(Candidate::critical).count());
        assertTrue(ids(test).containsAll(Set.of(101, 102)));
        assertEquals(16, test.stream().filter(Candidate::weakTopic).count());
    }

    @Test
    void adaptiveUsesNumbersFromParams() {
        AdaptiveParams params = new AdaptiveParams(1, 10, 0.5, 1, 0.7, 0.7, 0.5, 2);
        List<Candidate> bank = new ArrayList<>();
        for (int id = 1; id <= 60; id++) {
            bank.add(question(id, id % 20, mixed(id), 0.5, id % 20 < 10, false, false));
        }

        List<Candidate> test = questions(new TestGenerator(new Random(1)).adaptive(bank, params));

        assertEquals(10, test.size());
        assertEquals(5, test.stream().filter(Candidate::weakTopic).count());
        assertEquals(1, maxCount(test, Candidate::topicId));
    }

    @Test
    void adaptiveRelaxesOnlyWeakShareWhenThatIsEnough() {
        List<Candidate> test = adaptive(plainBank(10, 50), 1);

        assertEquals(20, test.size());
        assertEquals(10, test.stream().filter(Candidate::weakTopic).count());
        assertTrue(maxCount(test, TestGeneratorTest::level) <= 14);
        assertTrue(maxCount(test, Candidate::topicId) <= 3);
    }

    @Test
    void adaptiveRelaxesDifficultyBeforeTopicLimit() {
        // Усі питання середні: 14 одного рівня не вистачає, але тем досить
        List<Candidate> bank = new ArrayList<>();
        for (int id = 1; id <= 100; id++) {
            bank.add(question(id, id % 10, 0.5, 0.5, id % 10 < 8, false, false));
        }

        List<Candidate> test = adaptive(bank, 1);

        assertEquals(20, test.size());
        assertTrue(maxCount(test, Candidate::topicId) <= 3);
    }

    @Test
    void adaptiveRelaxesTopicBeforeCriticalLimit() {
        // Лише 2 теми; половина питань критичні
        List<Candidate> bank = new ArrayList<>();
        for (int id = 1; id <= 60; id++) {
            bank.add(question(id, id % 2, mixed(id), 0.5, true, id <= 30, false));
        }

        List<Candidate> test = adaptive(bank, 1);

        assertEquals(20, test.size());
        assertTrue(test.stream().filter(Candidate::critical).count() <= 5);
    }

    @Test
    void adaptiveRelaxesCriticalBeforeRecent() {
        // Нещодавні не критичні, але повторювати їх гірше, ніж узяти більше критичних
        List<Candidate> bank = new ArrayList<>();
        for (int id = 1; id <= 60; id++) {
            bank.add(question(id, id, mixed(id), 0.5, true, id <= 30, id > 30));
        }

        List<Candidate> test = adaptive(bank, 1);

        assertEquals(20, test.size());
        assertTrue(test.stream().noneMatch(Candidate::recent));
    }

    @Test
    void adaptiveRepeatsRecentOnlyWhenNothingElseIsLeft() {
        List<Candidate> bank = new ArrayList<>();
        for (int id = 1; id <= 48; id++) {
            bank.add(question(id, id, mixed(id), id <= 18 ? 0.1 : 0.9, true, false, id > 18));
        }

        List<Candidate> test = adaptive(bank, 1);

        assertEquals(20, test.size());
        assertEquals(2, test.stream().filter(Candidate::recent).count());
    }

    @Test
    void adaptiveIsShorterWhenBankIsTooSmall() {
        assertEquals(7, adaptive(plainBank(5, 2), 1).size());
        assertTrue(adaptive(List.of(), 1).isEmpty());
    }

    // ---------- Допоміжне ----------

    private static List<Candidate> adaptive(List<Candidate> bank, int seed) {
        return questions(new TestGenerator(new Random(seed)).adaptive(bank, PARAMS));
    }

    /** Звичайні питання з високим P, кожне у своїй темі: спершу слабкі, потім засвоєні. */
    private static List<Candidate> plainBank(int weak, int mastered) {
        List<Candidate> bank = new ArrayList<>();
        for (int id = 1; id <= weak + mastered; id++) {
            bank.add(question(id, id, mixed(id), 0.9, id <= weak, false, false));
        }
        return bank;
    }

    private static Candidate question(int id, int topic, double difficulty, double priority,
                                      boolean weak, boolean critical, boolean recent) {
        return new Candidate(id, topic, 1, difficulty, critical ? 1.0 : 0.4, priority, weak, critical, recent);
    }

    /** Рівні складності по черзі, щоб обмеження 14 не заважало. */
    private static double mixed(int id) {
        return new double[]{0.3, 0.5, 0.6}[id % 3];
    }

    private static int level(Candidate question) {
        return question.difficulty() < 0.4 ? 0 : question.difficulty() < 0.6 ? 1 : 2;
    }

    private static long maxCount(List<Candidate> test, Function<Candidate, Integer> key) {
        return test.stream().collect(Collectors.groupingBy(key, Collectors.counting()))
                .values().stream().mapToLong(Long::longValue).max().orElse(0);
    }

    private static Set<Integer> ids(List<Candidate> test) {
        return test.stream().map(Candidate::questionId).collect(Collectors.toSet());
    }

    /** 10 блоків по 3 теми (один блок з єдиною темою), частки складності й критичних схожі на справжній банк. */
    private static List<Candidate> bank() {
        double[] difficulties = {0.3, 0.4, 0.5, 0.4, 0.5, 0.3, 0.6, 0.4, 0.5, 0.4, 0.5, 0.7};
        List<Candidate> bank = new ArrayList<>();
        for (int block = 1; block <= BLOCKS; block++) {
            for (int i = 0; i < 36; i++) {
                int topic = block * 10 + (block == SINGLE_TOPIC_BLOCK ? 0 : i % 3);
                bank.add(candidate(bank.size() + 1, topic, block, difficulties[i / 3], i % 7 == 0));
            }
        }
        return bank;
    }

    private static Candidate candidate(int id, int topic, int block, double difficulty, boolean critical) {
        return new Candidate(id, topic, block, difficulty, critical ? 1.0 : 0.4, 0.5, true, critical, false);
    }

    private static List<Candidate> questions(List<SelectedQuestion> test) {
        return test.stream().map(SelectedQuestion::question).toList();
    }
}
