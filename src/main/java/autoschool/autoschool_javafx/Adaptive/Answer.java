package autoschool.autoschool_javafx.Adaptive;

/**
 * Відповідь студента на одне питання тесту.
 *
 * @param optionId обраний варіант (`id_варіанту`)
 * @param timeMs   час відповіді в мілісекундах
 */
record Answer(int questionId, int optionId, long timeMs) {
}
