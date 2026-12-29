package autoschool.autoschool_javafx.Adaptive;

/**
 * Питання, доступне студентові для тесту: рядок подання `пріоритет_питання` з блоком теми.
 *
 * @param difficulty  d
 * @param criticality C
 * @param priority    P, уже порахований у поданні за формулою (4)
 * @param weakTopic   тема слабка або ще не має оцінки
 * @param critical    критичне питання (`Обов_язкове`)
 * @param recent      було в одному з останніх тестів
 */
record Candidate(int questionId, int topicId, int blockId, double difficulty,
                 double criticality, double priority,
                 boolean weakTopic, boolean critical, boolean recent) {
}
