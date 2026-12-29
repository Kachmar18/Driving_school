package autoschool.autoschool_javafx.Adaptive;

/**
 * Активний набір із таблиці `параметри_адаптивності`.
 * Ваг w1-w4, τ_max і кількості нещодавніх тестів тут немає: їх враховує подання `пріоритет_питання`.
 *
 * @param questionCount     N, кількість питань у тесті
 * @param weakShare         r_w, частка питань зі слабких тем
 * @param threshold         θ: тема слабка, якщо M < θ
 * @param lambda            λ, вплив попереднього профілю у формулі (3)
 * @param initialMastery    M для теми, яка ще не має оцінки
 * @param minRepeatedErrors E_min, формула (12)
 */
record AdaptiveParams(int id, int questionCount, double weakShare, int maxPerTopic,
                      double threshold, double lambda, double initialMastery,
                      int minRepeatedErrors) {
}
