package autoschool.autoschool_javafx.Adaptive;

import autoschool.autoschool_javafx.Adaptive.KnowledgeProfile.Reason;
import autoschool.autoschool_javafx.Adaptive.KnowledgeProfile.TopicState;
import autoschool.autoschool_javafx.Adaptive.QuestionContent.Option;
import autoschool.autoschool_javafx.Adaptive.TestResult.TopicResult;
import autoschool.autoschool_javafx.DataBase;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Читання даних для діагностичного й адаптивного тестів і збереження завершеного тесту. */
final class AdaptiveTestRepository {

    private static final String SQL_HAS_PROFILE =
            "SELECT EXISTS (SELECT 1 FROM `рівень_майстерності` WHERE `id_студент` = ?)";

    private static final String SQL_PARAMS =
            "SELECT `id_параметрів`, `Кількість_питань`, `r_w`, `Макс_з_теми`, `Поріг`, `Лямбда`, " +
            "`Початкова_майстерність`, `Мін_повторних_помилок` " +
            "FROM `параметри_адаптивності` WHERE `Активний` = 1";

    private static final String SQL_CANDIDATES =
            "SELECT п.`id_питання`, п.`id_тема`, т.`id_блоку`, п.`Складність`, п.`Критичність`, п.`Пріоритет`, " +
            "п.`Тема_слабка`, п.`Обов_язкове`, п.`Нещодавнє` " +
            "FROM `пріоритет_питання` п JOIN `тема` т ON т.`id_тема` = п.`id_тема` " +
            "WHERE п.`id_студент` = ?";

    // %s - місце для списку параметрів "?, ?, ..."
    private static final String SQL_QUESTIONS =
            "SELECT п.`id_питання`, п.`Текст`, з.`Дані` " +
            "FROM `питання` п LEFT JOIN `зображення` з ON з.`id_зображення` = п.`id_зображення` " +
            "WHERE п.`id_питання` IN (%s)";

    private static final String SQL_OPTIONS =
            "SELECT `id_питання`, `id_варіанту`, `Текст`, `Правильний` FROM `варіант_відповіді` " +
            "WHERE `id_питання` IN (%s) ORDER BY `id_питання`, `Порядок`";

    private static final String SQL_TOPIC_NAMES =
            "SELECT `id_тема`, `Назва` FROM `тема` WHERE `id_тема` IN (%s)";

    private static final String SQL_MASTERY =
            "SELECT `id_тема`, `Майстерність`, `Повторні_помилки` FROM `рівень_майстерності` " +
            "WHERE `id_студент` = ? FOR UPDATE";

    private static final String SQL_TOPICS_WITH_ERRORS =
            "SELECT DISTINCT п.`id_тема` FROM `стан_питання` с JOIN `питання` п ON п.`id_питання` = с.`id_питання` " +
            "WHERE с.`id_студент` = ? AND с.`Помилок` > 0";

    private static final String SQL_OPEN_CRITICAL =
            "SELECT `id_тема`, `id_питання` FROM `пріоритет_питання` WHERE `id_студент` = ? AND `Критична_помилка` = 1";

    private static final String SQL_INSERT_TEST =
            "INSERT INTO `тести_теорія` (`Назва`, `Максимум_балів`, `Результати`, `id_студент`, `Режим`, " +
            "`Дата_завершення`, `id_параметрів`) VALUES (?, ?, ?, ?, ?, NOW(), ?)";

    private static final String SQL_INSERT_HISTORY =
            "INSERT INTO `історія_відповідей` (`id_текстування`, `id_питання`, `id_студент`, `Порядок`, `Джерело`, " +
            "`Пріоритет`, `id_обраного_варіанту`, `Правильно`, `Час_мс`, `Повторна_помилка`, " +
            "`Майстерність_до`, `Майстерність_після`, `Дата_відповіді`) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, IF(?, NOW(), NULL))";

    private static final String SQL_SAVE_QUESTION_STATE =
            "INSERT INTO `стан_питання` (`id_студент`, `id_питання`, `Останній_показ`, `Показів`, `Помилок`, " +
            "`Остання_правильна`) VALUES (?, ?, NOW(), 1, ?, ?) AS нове " +
            "ON DUPLICATE KEY UPDATE `Останній_показ` = нове.`Останній_показ`, " +
            "`Показів` = `стан_питання`.`Показів` + 1, `Помилок` = `стан_питання`.`Помилок` + нове.`Помилок`, " +
            "`Остання_правильна` = нове.`Остання_правильна`";

    private static final String SQL_SAVE_MASTERY =
            "INSERT INTO `рівень_майстерності` (`id_студент`, `id_тема`, `Майстерність`, `Повторні_помилки`, " +
            "`Критичні_помилки`, `Останнє_повторення`) VALUES (?, ?, ?, ?, ?, NOW()) AS нове " +
            "ON DUPLICATE KEY UPDATE `Майстерність` = нове.`Майстерність`, " +
            "`Повторні_помилки` = нове.`Повторні_помилки`, `Критичні_помилки` = нове.`Критичні_помилки`, " +
            "`Останнє_повторення` = нове.`Останнє_повторення`";

    private static final String SQL_INSERT_RECOMMENDATION =
            "INSERT INTO `рекомендація` (`id_студент`, `id_тема`, `id_текстування`, `Причини`, `Майстерність`) " +
            "VALUES (?, ?, ?, ?, ?)";

    /** Готовий до проходження тест: режим за профілем студента, підібрані питання та їхній вміст. */
    AdaptiveTest createTest(int studentId) throws SQLException {
        try (Connection connection = connect()) {
            return createTest(connection, studentId, new TestGenerator(new Random()));
        }
    }

    static AdaptiveTest createTest(Connection connection, int studentId, TestGenerator generator) throws SQLException {
        boolean diagnostic = isDiagnostic(connection, studentId);
        AdaptiveParams params = loadParams(connection);
        List<Candidate> candidates = loadCandidates(connection, studentId);
        List<SelectedQuestion> questions = diagnostic
                ? generator.diagnostic(candidates) : generator.adaptive(candidates, params);
        if (questions.isEmpty()) {
            throw new SQLException("Для студента " + studentId + " немає доступних питань");
        }

        List<Integer> questionIds = questions.stream().map(selected -> selected.question().questionId()).toList();
        Set<Integer> topicIds = questions.stream()
                .map(selected -> selected.question().topicId()).collect(Collectors.toSet());
        return new AdaptiveTest(studentId, diagnostic, params, questions,
                loadContent(connection, questionIds), loadTopicNames(connection, topicIds));
    }

    /** Профілю ще немає - студент проходить діагностичний тест, інакше адаптивний. */
    static boolean isDiagnostic(Connection connection, int studentId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SQL_HAS_PROFILE)) {
            statement.setInt(1, studentId);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return !rows.getBoolean(1);
            }
        }
    }

    /** Активний набір параметрів; база не дозволяє мати два активні. */
    static AdaptiveParams loadParams(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SQL_PARAMS);
             ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                throw new SQLException("У таблиці `параметри_адаптивності` немає активного набору");
            }
            return new AdaptiveParams(
                    rows.getInt("id_параметрів"),
                    rows.getInt("Кількість_питань"),
                    rows.getDouble("r_w"),
                    rows.getInt("Макс_з_теми"),
                    rows.getDouble("Поріг"),
                    rows.getDouble("Лямбда"),
                    rows.getDouble("Початкова_майстерність"),
                    rows.getInt("Мін_повторних_помилок"));
        }
    }

    /** Усі активні питання для категорії студента, вже з пріоритетом P. Без текстів і зображень. */
    static List<Candidate> loadCandidates(Connection connection, int studentId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SQL_CANDIDATES)) {
            statement.setInt(1, studentId);
            try (ResultSet rows = statement.executeQuery()) {
                List<Candidate> candidates = new ArrayList<>();
                while (rows.next()) {
                    candidates.add(new Candidate(
                            rows.getInt("id_питання"),
                            rows.getInt("id_тема"),
                            rows.getInt("id_блоку"),
                            rows.getDouble("Складність"),
                            rows.getDouble("Критичність"),
                            rows.getDouble("Пріоритет"),
                            rows.getBoolean("Тема_слабка"),
                            rows.getBoolean("Обов_язкове"),
                            rows.getBoolean("Нещодавнє")));
                }
                return candidates;
            }
        }
    }

    /** Тексти, варіанти й зображення вибраних питань; ключ - id питання. */
    static Map<Integer, QuestionContent> loadContent(Connection connection, Collection<Integer> questionIds)
            throws SQLException {
        Map<Integer, List<Option>> options = loadOptions(connection, questionIds);
        Map<Integer, QuestionContent> content = new HashMap<>();
        try (PreparedStatement statement = prepareForIds(connection, SQL_QUESTIONS, questionIds);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                int id = rows.getInt("id_питання");
                content.put(id, new QuestionContent(id, rows.getString("Текст"), rows.getBytes("Дані"),
                        options.getOrDefault(id, List.of())));
            }
        }
        return content;
    }

    private static Map<Integer, String> loadTopicNames(Connection connection, Collection<Integer> topicIds)
            throws SQLException {
        Map<Integer, String> names = new HashMap<>();
        try (PreparedStatement statement = prepareForIds(connection, SQL_TOPIC_NAMES, topicIds);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                names.put(rows.getInt("id_тема"), rows.getString("Назва"));
            }
        }
        return names;
    }

    private static Map<Integer, List<Option>> loadOptions(Connection connection, Collection<Integer> questionIds)
            throws SQLException {
        Map<Integer, List<Option>> options = new HashMap<>();
        try (PreparedStatement statement = prepareForIds(connection, SQL_OPTIONS, questionIds);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                options.computeIfAbsent(rows.getInt("id_питання"), id -> new ArrayList<>())
                        .add(new Option(rows.getInt("id_варіанту"), rows.getString("Текст"),
                                rows.getBoolean("Правильний")));
            }
        }
        return options;
    }

    /**
     * Зберігає завершений тест однією транзакцією: тест, відповіді, стан питань, профіль і поради.
     * Після помилки в базі не лишається нічого з цього тесту.
     *
     * @param answers відповіді студента; питання без відповіді зберігається як неправильне
     */
    TestResult save(AdaptiveTest test, List<Answer> answers) throws SQLException {
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                TestResult result = save(connection, test, answers);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    /** Те саме в уже відкритій транзакції; підтверджує або відкочує її той, хто викликає. */
    static TestResult save(Connection connection, AdaptiveTest test, List<Answer> answers) throws SQLException {
        Map<Integer, Answer> answerByQuestion = answersByQuestion(test, answers);
        Set<Integer> correctIds = test.questions().stream()
                .map(selected -> selected.question().questionId())
                .filter(id -> test.isCorrect(id, answerByQuestion.get(id)))
                .collect(Collectors.toSet());

        // Попередній стан читається до запису відповідей: від нього залежать повторні помилки
        KnowledgeProfile profile = new KnowledgeProfile(test.params());
        Map<Integer, List<Candidate>> askedByTopic = test.questions().stream()
                .map(SelectedQuestion::question)
                .collect(Collectors.groupingBy(Candidate::topicId, TreeMap::new, Collectors.toList()));
        Map<Integer, TopicState> before = loadTopicStates(connection, test, askedByTopic.keySet());
        Map<Integer, TopicState> after = new TreeMap<>();
        askedByTopic.forEach((topicId, asked) ->
                after.put(topicId, profile.afterTest(before.get(topicId), asked, correctIds, test.diagnostic())));

        int testId = insertTest(connection, test, correctIds.size());
        insertHistory(connection, test, testId, answerByQuestion, correctIds, profile, before, after);
        saveQuestionStates(connection, test, correctIds);
        saveMastery(connection, test.studentId(), after.values());

        List<TopicResult> topics = new ArrayList<>();
        askedByTopic.forEach((topicId, asked) -> {
            int correctCount = (int) asked.stream().filter(q -> correctIds.contains(q.questionId())).count();
            TopicState state = after.get(topicId);
            topics.add(new TopicResult(topicId, test.topicNames().get(topicId), asked.size(), correctCount,
                    state.mastery(), profile.recommend(state)));
        });
        topics.sort(Comparator.comparingDouble(TopicResult::mastery));
        insertRecommendations(connection, test.studentId(), testId, topics);

        return new TestResult(testId, correctIds.size(), test.questions().size(), topics);
    }

    private static Map<Integer, Answer> answersByQuestion(AdaptiveTest test, List<Answer> answers) {
        Set<Integer> asked = test.questions().stream()
                .map(selected -> selected.question().questionId()).collect(Collectors.toSet());
        Map<Integer, Answer> byQuestion = new HashMap<>();
        for (Answer answer : answers) {
            if (!asked.contains(answer.questionId())) {
                throw new IllegalArgumentException("Питання " + answer.questionId() + " не було в тесті");
            }
            if (byQuestion.put(answer.questionId(), answer) != null) {
                throw new IllegalArgumentException("Дві відповіді на питання " + answer.questionId());
            }
        }
        return byQuestion;
    }

    /** Стан тем до тесту. */
    private static Map<Integer, TopicState> loadTopicStates(Connection connection, AdaptiveTest test,
                                                            Set<Integer> topicIds) throws SQLException {
        Set<Integer> topicsWithErrors = new HashSet<>();
        try (PreparedStatement statement = prepareForStudent(connection, SQL_TOPICS_WITH_ERRORS, test.studentId());
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                topicsWithErrors.add(rows.getInt("id_тема"));
            }
        }

        Map<Integer, Set<Integer>> openCritical = new HashMap<>();
        try (PreparedStatement statement = prepareForStudent(connection, SQL_OPEN_CRITICAL, test.studentId());
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                openCritical.computeIfAbsent(rows.getInt("id_тема"), id -> new HashSet<>())
                        .add(rows.getInt("id_питання"));
            }
        }

        Map<Integer, TopicState> states = new HashMap<>();
        for (int topicId : topicIds) {
            states.put(topicId, new TopicState(topicId, test.params().initialMastery(), false, 0,
                    topicsWithErrors.contains(topicId), openCritical.getOrDefault(topicId, Set.of())));
        }
        try (PreparedStatement statement = prepareForStudent(connection, SQL_MASTERY, test.studentId());
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                double mastery = rows.getDouble("Майстерність");
                int repeatedErrors = rows.getInt("Повторні_помилки");
                states.computeIfPresent(rows.getInt("id_тема"), (topicId, state) -> new TopicState(topicId,
                        mastery, true, repeatedErrors, state.hadErrors(), state.openCriticalQuestions()));
            }
        }
        return states;
    }

    private static int insertTest(Connection connection, AdaptiveTest test, int correctCount) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SQL_INSERT_TEST, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, test.diagnostic() ? "Діагностичний тест" : "Адаптивний тест");
            statement.setInt(2, test.questions().size());
            statement.setInt(3, correctCount);
            statement.setInt(4, test.studentId());
            statement.setString(5, test.diagnostic() ? "діагностичний" : "адаптивний");
            statement.setInt(6, test.params().id());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }

    private static void insertHistory(Connection connection, AdaptiveTest test, int testId,
                                      Map<Integer, Answer> answers, Set<Integer> correctIds, KnowledgeProfile profile,
                                      Map<Integer, TopicState> before, Map<Integer, TopicState> after)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SQL_INSERT_HISTORY)) {
            for (SelectedQuestion selected : test.questions()) {
                Candidate question = selected.question();
                Answer answer = answers.get(question.questionId());
                boolean correct = correctIds.contains(question.questionId());
                TopicState topicBefore = before.get(question.topicId());

                statement.setInt(1, testId);
                statement.setInt(2, question.questionId());
                statement.setInt(3, test.studentId());
                statement.setInt(4, selected.order());
                statement.setString(5, storedName(selected.source()));
                statement.setDouble(6, question.priority());
                statement.setObject(7, answer == null ? null : answer.optionId(), Types.INTEGER);
                statement.setBoolean(8, correct);
                statement.setObject(9, answer == null ? null : answer.timeMs(), Types.BIGINT);
                statement.setBoolean(10, profile.isRepeatedError(topicBefore, correct));
                statement.setObject(11, topicBefore.rated() ? topicBefore.mastery() : null, Types.DOUBLE);
                statement.setDouble(12, after.get(question.topicId()).mastery());
                statement.setBoolean(13, answer != null);
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void saveQuestionStates(Connection connection, AdaptiveTest test, Set<Integer> correctIds)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SQL_SAVE_QUESTION_STATE)) {
            for (SelectedQuestion selected : test.questions()) {
                int questionId = selected.question().questionId();
                boolean correct = correctIds.contains(questionId);
                statement.setInt(1, test.studentId());
                statement.setInt(2, questionId);
                statement.setInt(3, correct ? 0 : 1);
                statement.setBoolean(4, correct);
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void saveMastery(Connection connection, int studentId, Collection<TopicState> states)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SQL_SAVE_MASTERY)) {
            for (TopicState state : states) {
                statement.setInt(1, studentId);
                statement.setInt(2, state.topicId());
                statement.setDouble(3, state.mastery());
                statement.setInt(4, state.repeatedErrors());
                statement.setInt(5, state.openCriticalQuestions().size());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void insertRecommendations(Connection connection, int studentId, int testId,
                                              List<TopicResult> topics) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SQL_INSERT_RECOMMENDATION)) {
            for (TopicResult topic : topics) {
                if (topic.reasons().isEmpty()) {
                    continue;
                }
                statement.setInt(1, studentId);
                statement.setInt(2, topic.topicId());
                statement.setInt(3, testId);
                statement.setString(4, topic.reasons().stream()
                        .map(AdaptiveTestRepository::storedName).collect(Collectors.joining(",")));
                statement.setDouble(5, topic.mastery());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    // Значення в базі завжди українською, незалежно від мови інтерфейсу
    private static String storedName(SelectedQuestion.Source source) {
        return switch (source) {
            case DIAGNOSTIC -> "діагностика";
            case WEAK -> "слабка";
            case RETENTION -> "утримання";
        };
    }

    private static String storedName(Reason reason) {
        return switch (reason) {
            case LOW_MASTERY -> "низька_майстерність";
            case REPEATED_ERRORS -> "повторні_помилки";
            case CRITICAL_ERRORS -> "критичні_помилки";
        };
    }

    private static PreparedStatement prepareForStudent(Connection connection, String sql, int studentId)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setInt(1, studentId);
        return statement;
    }

    private static PreparedStatement prepareForIds(Connection connection, String sql, Collection<Integer> ids)
            throws SQLException {
        String placeholders = String.join(", ", Collections.nCopies(ids.size(), "?"));
        PreparedStatement statement = connection.prepareStatement(sql.formatted(placeholders));
        int index = 1;
        for (int id : ids) {
            statement.setInt(index++, id);
        }
        return statement;
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(DataBase.DATABASEURL, DataBase.USERNAME, DataBase.PASSWORD);
    }
}
