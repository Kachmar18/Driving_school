package autoschool.autoschool_javafx.Adaptive;

/**
 * Ліміти підбору питань, яких немає у статті. Їх використовує лише генератор тесту,
 * тому вони тут, а не в таблиці `параметри_адаптивності`.
 */
final class SelectionLimits {

    /** Склад діагностичного тесту за складністю питань. */
    static final int DIAGNOSTIC_EASY = 5;
    static final int DIAGNOSTIC_MEDIUM = 12;
    static final int DIAGNOSTIC_HARD = 3;

    /** Діагностика бере однакову кількість питань з кожного блоку тем. */
    static final int DIAGNOSTIC_PER_BLOCK = 2;

    /** Скільки випадкових наборів перебрати, перш ніж узяти найближчий до умов. */
    static final int DIAGNOSTIC_ATTEMPTS = 5000;

    /** Межі рівнів складності: легкі d < 0.4, середні 0.4 <= d < 0.6, складні d >= 0.6. */
    static final double MEDIUM_FROM = 0.4;
    static final double HARD_FROM = 0.6;

    /** Скільки критичних питань має бути в кожному тесті. */
    static final int MIN_CRITICAL = 3;
    static final int MAX_CRITICAL = 5;

    /** Найбільше питань одного рівня складності в адаптивному тесті. */
    static final int MAX_SAME_DIFFICULTY = 14;

    private SelectionLimits() {
    }
}
