package autoschool.autoschool_javafx.Adaptive;

/**
 * Питання, яке потрапило в тест.
 *
 * @param order номер у тесті, з 1
 */
record SelectedQuestion(Candidate question, int order, Source source) {

    /** Чому питання потрапило в тест; у `історія_відповідей`.`Джерело` зберігається українською. */
    enum Source {
        /** `діагностика` */
        DIAGNOSTIC,
        /** `слабка` */
        WEAK,
        /** `утримання` */
        RETENTION
    }
}
