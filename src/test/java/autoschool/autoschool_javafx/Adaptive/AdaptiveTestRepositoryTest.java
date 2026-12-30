package autoschool.autoschool_javafx.Adaptive;

import autoschool.autoschool_javafx.Adaptive.QuestionContent.Option;
import autoschool.autoschool_javafx.Adaptive.TestResult.TopicResult;
import autoschool.autoschool_javafx.DataBase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Працює зі справжньою базою з db.properties; без бази тести пропускаються.
 * Тести збереження пишуть у транзакції, яку відкочують, тому рядків після себе не лишають.
 */
class AdaptiveTestRepositoryTest {

    private static int studentId;

    private static Connection database;

    private final AdaptiveTestRepository repository = new AdaptiveTestRepository();

    @BeforeAll
    static void findStudent() throws SQLException {
        try {
            database = connect();
        } catch (SQLException e) {
            assumeTrue(false, "База недоступна: " + e.getMessage());
        }
        try (Statement statement = database.createStatement();
             ResultSet rows = statement.executeQuery("SELECT MIN(`id_студент`) FROM `студент`")) {
            rows.next();
            studentId = rows.getInt(1);
        }
        assumeTrue(studentId > 0, "У базі немає студентів");
    }

    @AfterAll
    static void closeConnection() throws SQLException {
        if (database != null) {
            database.close();
        }
    }

    @Test
    void studentWithoutProfileGetsDiagnosticTest() throws SQLException {
        assertTrue(AdaptiveTestRepository.isDiagnostic(database, -1));
    }

    @Test
    void activeParamsAreRead() throws SQLException {
        AdaptiveParams params = AdaptiveTestRepository.loadParams(database);

        assertTrue(params.id() > 0);
        assertEquals(20, params.questionCount());
        assertEquals(0.8, params.weakShare());
        assertEquals(3, params.maxPerTopic());
        assertEquals(0.7, params.threshold());
        assertEquals(0.7, params.lambda());
        assertEquals(0.5, params.initialMastery());
        assertEquals(2, params.minRepeatedErrors());
    }

    @Test
    void candidatesCoverAllBlocksWithoutDuplicates() throws SQLException {
        List<Candidate> candidates = AdaptiveTestRepository.loadCandidates(database, studentId);

        assertEquals(candidates.size(), candidates.stream().map(Candidate::questionId).distinct().count());
        assertEquals(10, candidates.stream().map(Candidate::blockId).distinct().count());
        assertTrue(candidates.stream().allMatch(q -> q.priority() > 0 && q.priority() <= 1));
        assertTrue(candidates.stream().allMatch(q -> q.critical() == (q.criticality() == 1.0)));
        assertTrue(AdaptiveTestRepository.loadCandidates(database, -1).isEmpty());
    }

    @Test
    void createdTestHasContentForItsQuestionsOnly() throws SQLException {
        AdaptiveTest test = repository.createTest(studentId);

        assertEquals(studentId, test.studentId());
        assertEquals(20, test.questions().size());
        assertEquals(test.questions().stream().map(q -> q.question().questionId()).collect(Collectors.toSet()),
                test.content().keySet());
        assertEquals(test.questions().stream().map(q -> q.question().topicId()).collect(Collectors.toSet()),
                test.topicNames().keySet());
        test.content().values().forEach(question -> {
            assertFalse(question.text().isBlank());
            assertTrue(question.options().size() >= 2, "питання " + question.questionId());
            assertEquals(1, question.options().stream().filter(Option::correct).count(),
                    "питання " + question.questionId());
        });
    }

    @Test
    void studentWithoutQuestionsGetsNoTest() {
        assertThrows(SQLException.class, () -> repository.createTest(-1));
    }

    @Test
    void imagesAreJpegOrPngAndMissingImageIsNull() throws SQLException {
        List<Integer> ids = AdaptiveTestRepository.loadCandidates(database, studentId).stream().map(Candidate::questionId).toList();
        List<byte[]> images = AdaptiveTestRepository.loadContent(database, ids).values().stream()
                .map(QuestionContent::image).toList();

        assertTrue(images.stream().anyMatch(image -> image == null));
        List<byte[]> present = images.stream().filter(image -> image != null).toList();
        assertFalse(present.isEmpty());
        assertTrue(present.stream().allMatch(image ->
                (image[0] == (byte) 0xFF && image[1] == (byte) 0xD8) || (image[0] == (byte) 0x89 && image[1] == 'P')));
    }

    // ---------- Збереження ----------

    @Test
    void diagnosticThenAdaptiveTestAreSaved() throws SQLException {
        inRolledBackTransaction((connection, student) -> {
            // Діагностика: критичні й кожне третє питання неправильні, останнє без відповіді
            assertTrue(AdaptiveTestRepository.isDiagnostic(connection, student));
            AdaptiveTest first = generate(connection, student);
            Set<Integer> firstCorrect = first.questions().stream()
                    .filter(q -> !q.question().critical() && q.order() % 3 != 0 && q.order() != 20)
                    .map(q -> q.question().questionId()).collect(Collectors.toSet());
            List<Answer> answers = answers(first, firstCorrect);
            answers.removeIf(answer -> answer.questionId() == first.questions().get(19).question().questionId());

            TestResult firstResult = AdaptiveTestRepository.save(connection, first, answers);

            assertEquals(firstCorrect.size(), firstResult.correctCount());
            assertEquals(20, firstResult.questionCount());
            assertEquals(1, count(connection, "SELECT COUNT(*) FROM `тести_теорія` WHERE `id_текстування` = "
                    + firstResult.testId() + " AND `id_студент` = " + student + " AND `Назва` = 'Діагностичний тест'"
                    + " AND `Режим` = 'діагностичний' AND `Максимум_балів` = 20 AND `Результати` = "
                    + firstCorrect.size() + " AND `id_параметрів` = " + first.params().id()
                    + " AND `Дата_завершення` IS NOT NULL"));
            String history = "SELECT COUNT(*) FROM `історія_відповідей` WHERE `id_текстування` = " + firstResult.testId();
            assertEquals(20, count(connection, history + " AND `Джерело` = 'діагностика' AND `Майстерність_до` IS NULL"
                    + " AND `Повторна_помилка` = 0"));
            assertEquals(firstCorrect.size(), count(connection, history + " AND `Правильно` = 1"));
            assertEquals(19, count(connection, history + " AND `Час_мс` = 1500 AND `Дата_відповіді` IS NOT NULL"));
            assertEquals(1, count(connection, history + " AND `Порядок` = 20 AND `id_обраного_варіанту` IS NULL"
                    + " AND `Дата_відповіді` IS NULL AND `Правильно` = 0"));

            Map<Integer, Double> firstMastery = mastery(connection, student);
            assertEquals(shares(first, firstCorrect), firstMastery);
            long criticalErrors = first.questions().stream().filter(q -> q.question().critical()).count();
            assertEquals(criticalErrors, count(connection,
                    "SELECT SUM(`Критичні_помилки`) FROM `рівень_майстерності` WHERE `id_студент` = " + student));
            assertEquals(criticalErrors, count(connection,
                    "SELECT SUM(`Критичні_помилки`) FROM `профіль_теми` WHERE `id_студент` = " + student));
            assertEquals(firstMastery.values().stream().filter(m -> m < 0.7).count(), count(connection,
                    "SELECT COUNT(*) FROM `рекомендація` WHERE `id_текстування` = " + firstResult.testId()
                            + " AND FIND_IN_SET('низька_майстерність', `Причини`)"));
            assertEquals(criticalErrors > 0, count(connection,
                    "SELECT COUNT(*) FROM `рекомендація` WHERE `id_текстування` = " + firstResult.testId()
                            + " AND FIND_IN_SET('критичні_помилки', `Причини`)") > 0);

            // Результат для екрана: усі теми тесту, від найслабшої
            assertEquals(firstMastery, firstResult.topics().stream()
                    .collect(Collectors.toMap(TopicResult::topicId, TopicResult::mastery)));
            assertEquals(firstResult.topics().stream().map(TopicResult::mastery).sorted().toList(),
                    firstResult.topics().stream().map(TopicResult::mastery).toList());
            assertEquals(20, firstResult.topics().stream().mapToInt(TopicResult::askedCount).sum());
            assertEquals(firstCorrect.size(), firstResult.topics().stream().mapToInt(TopicResult::correctCount).sum());
            assertTrue(firstResult.topics().stream().noneMatch(topic -> topic.topicName().isBlank()));

            // Адаптивний: усі відповіді неправильні
            assertFalse(AdaptiveTestRepository.isDiagnostic(connection, student));
            Set<Integer> topicsWithErrors = first.questions().stream().map(SelectedQuestion::question)
                    .filter(q -> !firstCorrect.contains(q.questionId())).map(Candidate::topicId).collect(Collectors.toSet());
            AdaptiveTest second = generate(connection, student);
            assertFalse(second.diagnostic());
            assertTrue(second.questions().stream().noneMatch(q -> first.content().containsKey(q.question().questionId())));

            TestResult secondResult = AdaptiveTestRepository.save(connection, second, answers(second, Set.of()));

            assertEquals(0, secondResult.correctCount());
            Map<Integer, Double> expected = new HashMap<>(firstMastery);
            shares(second, Set.of()).forEach((topic, share) -> expected.put(topic,
                    Math.round(0.7 * firstMastery.getOrDefault(topic, 0.5) * 10_000) / 10_000.0));
            assertEquals(expected, mastery(connection, student));
            long repeated = second.questions().stream()
                    .filter(q -> topicsWithErrors.contains(q.question().topicId())).count();
            assertTrue(repeated > 0);
            assertEquals(repeated, count(connection, "SELECT COUNT(*) FROM `історія_відповідей` WHERE `id_текстування` = "
                    + secondResult.testId() + " AND `Повторна_помилка` = 1 AND `Джерело` IN ('слабка', 'утримання')"));
            assertEquals(40, count(connection,
                    "SELECT SUM(`Показів`) FROM `стан_питання` WHERE `id_студент` = " + student));
            assertEquals(40 - firstCorrect.size(), count(connection,
                    "SELECT SUM(`Помилок`) FROM `стан_питання` WHERE `id_студент` = " + student));
            assertEquals(secondResult.topics().stream().filter(topic -> !topic.reasons().isEmpty()).count(),
                    count(connection, "SELECT COUNT(*) FROM `рекомендація` WHERE `id_текстування` = "
                            + secondResult.testId()));
        });
    }

    @Test
    void repeatedQuestionUpdatesItsStateAndClearsCriticalError() throws SQLException {
        inRolledBackTransaction((connection, student) -> {
            AdaptiveTest test = generate(connection, student);
            Set<Integer> all = Set.copyOf(test.content().keySet());

            AdaptiveTestRepository.save(connection, test, answers(test, Set.of()));
            AdaptiveTestRepository.save(connection, test, answers(test, all));

            assertEquals(20, count(connection, "SELECT COUNT(*) FROM `стан_питання` WHERE `id_студент` = " + student
                    + " AND `Показів` = 2 AND `Помилок` = 1 AND `Остання_правильна` = 1"));
            assertEquals(0, count(connection,
                    "SELECT SUM(`Критичні_помилки`) FROM `рівень_майстерності` WHERE `id_студент` = " + student));
        });
    }

    @Test
    void answersThatDoNotMatchTestAreRejected() throws SQLException {
        inRolledBackTransaction((connection, student) -> {
            AdaptiveTest test = generate(connection, student);
            Answer answer = answers(test, Set.of()).get(0);

            assertThrows(IllegalArgumentException.class,
                    () -> AdaptiveTestRepository.save(connection, test, List.of(answer, answer)));
            assertThrows(IllegalArgumentException.class,
                    () -> AdaptiveTestRepository.save(connection, test, List.of(new Answer(-1, 1, 0))));
        });
    }

    @Test
    void failedSaveLeavesNothingInDatabase() throws SQLException {
        try (Connection connection = connect()) {
            AdaptiveTest test = generate(connection, studentId);
            List<Answer> answers = answers(test, Set.of());
            // Варіант чужого питання: тест уже вставлено, а відповідь база відхиляє
            answers.set(0, new Answer(answers.get(0).questionId(), answers.get(1).optionId(), 1500));
            String tests = "SELECT COUNT(*) FROM `тести_теорія` WHERE `id_студент` = " + studentId;
            long before = count(connection, tests);

            assertThrows(SQLException.class, () -> repository.save(test, answers));

            assertEquals(before, count(connection, tests));
        }
    }

    // ---------- Допоміжне ----------

    private interface DatabaseCheck {
        void run(Connection connection, int student) throws SQLException;
    }

    /** Створює тимчасового студента, виконує перевірку і відкочує все разом зі студентом. */
    private static void inRolledBackTransaction(DatabaseCheck check) throws SQLException {
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO `студент` (`Ім'я`, `По-батькові`, `Прізвище`, `Дата_народження`, `Номер_телефону`, "
                            + "`E-mail`, `Стать`, `Категорія`) "
                            + "VALUES ('Тест', 'Тест', 'Тест', '2000-01-01', '-', '-', '-', 'B')",
                    Statement.RETURN_GENERATED_KEYS)) {
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    keys.next();
                    check.run(connection, keys.getInt(1));
                }
            } finally {
                connection.rollback();
            }
        }
    }

    private static AdaptiveTest generate(Connection connection, int student) throws SQLException {
        return AdaptiveTestRepository.createTest(connection, student, new TestGenerator(new Random(7)));
    }

    /** Відповіді на всі питання: правильні для correctIds, решта неправильні. */
    private static List<Answer> answers(AdaptiveTest test, Set<Integer> correctIds) {
        List<Answer> answers = new ArrayList<>();
        for (SelectedQuestion selected : test.questions()) {
            int id = selected.question().questionId();
            Option option = test.content().get(id).options().stream()
                    .filter(o -> o.correct() == correctIds.contains(id)).findFirst().orElseThrow();
            answers.add(new Answer(id, option.id(), 1500));
        }
        return answers;
    }

    /** Частка правильних відповідей у кожній темі тесту, до 4 знаків. */
    private static Map<Integer, Double> shares(AdaptiveTest test, Set<Integer> correctIds) {
        return test.questions().stream().map(SelectedQuestion::question).collect(Collectors.groupingBy(
                Candidate::topicId, Collectors.collectingAndThen(
                        Collectors.averagingDouble(q -> correctIds.contains(q.questionId()) ? 1 : 0),
                        share -> Math.round(share * 10_000) / 10_000.0)));
    }

    private static Map<Integer, Double> mastery(Connection connection, int student) throws SQLException {
        Map<Integer, Double> mastery = new HashMap<>();
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(
                "SELECT `id_тема`, `Майстерність` FROM `рівень_майстерності` WHERE `id_студент` = " + student)) {
            while (rows.next()) {
                mastery.put(rows.getInt(1), rows.getDouble(2));
            }
        }
        return mastery;
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(DataBase.DATABASEURL, DataBase.USERNAME, DataBase.PASSWORD);
    }
}
