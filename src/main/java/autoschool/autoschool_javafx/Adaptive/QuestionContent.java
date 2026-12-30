package autoschool.autoschool_javafx.Adaptive;

import java.util.List;

/**
 * Те, що студент бачить на екрані: текст питання, зображення і варіанти відповіді.
 *
 * @param image   дані зображення (JPEG або PNG) або null, якщо його немає
 * @param options варіанти в порядку показу
 */
record QuestionContent(int questionId, String text, byte[] image, List<Option> options) {

    /** @param id `id_варіанту` */
    record Option(int id, String text, boolean correct) {
    }
}
