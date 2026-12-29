package autoschool.autoschool_javafx.Adaptive;

import autoschool.autoschool_javafx.Adaptive.SelectedQuestion.Source;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Підбір питань для тесту. Лише логіка: питання з бази читає і тест зберігає інший клас. */
final class TestGenerator {

    private enum Level {
        EASY, MEDIUM, HARD
    }

    /** Обмеження адаптивного тесту в тому порядку, в якому їх послаблюють, коли питань бракує. */
    private enum Limit {
        WEAK_SHARE, DIFFICULTY, TOPIC, CRITICAL, RECENT
    }

    private final Random random;

    TestGenerator(Random random) {
        this.random = random;
    }

    /**
     * Діагностичний тест: по 2 питання з кожного блоку, 5 легких, 12 середніх і 3 складні,
     * від 3 до 5 критичних. Перебирає випадкові набори, доки один не виконає всі умови;
     * якщо спроби закінчились, бере найближчий.
     *
     * @param candidates усі питання, доступні студентові
     */
    List<SelectedQuestion> diagnostic(List<Candidate> candidates) {
        Collection<List<Candidate>> blocks = candidates.stream()
                .collect(Collectors.groupingBy(Candidate::blockId, TreeMap::new, Collectors.toList()))
                .values();

        List<Candidate> best = List.of();
        int bestDeviation = Integer.MAX_VALUE;
        for (int attempt = 0; attempt < SelectionLimits.DIAGNOSTIC_ATTEMPTS && bestDeviation > 0; attempt++) {
            List<Candidate> set = new ArrayList<>();
            for (List<Candidate> block : blocks) {
                set.addAll(pickFromBlock(block));
            }

            int deviation = diagnosticDeviation(set);
            if (deviation < bestDeviation) {
                best = set;
                bestDeviation = deviation;
            }
        }
        return shuffled(best, question -> Source.DIAGNOSTIC);
    }

    /**
     * Адаптивний тест: питання з найбільшим пріоритетом P, частка r_w зі слабких тем, решта із засвоєних.
     * Спершу беруться 3 критичні питання, вони входять у ті самі частки. Якщо за всіма обмеженнями
     * питань бракує, обмеження знімаються по одному в порядку {@link Limit}.
     *
     * @param candidates усі питання, доступні студентові
     */
    List<SelectedQuestion> adaptive(List<Candidate> candidates, AdaptiveParams params) {
        // Сортування стабільне, тому питання з однаковим P лишаються у випадковому порядку
        List<Candidate> ordered = new ArrayList<>(candidates);
        Collections.shuffle(ordered, random);
        ordered.sort(Comparator.comparingDouble(Candidate::priority).reversed());

        AdaptiveSelection selection = new AdaptiveSelection(ordered, params);
        selection.add(question -> question.critical() && question.weakTopic(), selection::hasEnoughCritical);
        selection.add(Candidate::critical, selection::hasEnoughCritical);
        selection.add(question -> true, selection::isFull);
        for (Limit limit : Limit.values()) {
            selection.relax(limit);
            selection.add(question -> true, selection::isFull);
        }
        return shuffled(selection.chosen, question -> question.weakTopic() ? Source.WEAK : Source.RETENTION);
    }

    /** Набір адаптивного тесту, який поступово наповнюється, і лічильники для його обмежень. */
    private static final class AdaptiveSelection {

        private final List<Candidate> ordered;
        private final AdaptiveParams params;
        private final int weakQuota;
        private final Set<Limit> limits = EnumSet.allOf(Limit.class);

        private final Set<Candidate> chosen = new LinkedHashSet<>();
        private final Map<Integer, Integer> perTopic = new HashMap<>();
        private final Map<Level, Integer> perLevel = new EnumMap<>(Level.class);
        private int weak;
        private int critical;

        AdaptiveSelection(List<Candidate> ordered, AdaptiveParams params) {
            this.ordered = ordered;
            this.params = params;
            this.weakQuota = (int) Math.round(params.questionCount() * params.weakShare());
        }

        boolean isFull() {
            return chosen.size() >= params.questionCount();
        }

        boolean hasEnoughCritical() {
            return isFull() || critical >= SelectionLimits.MIN_CRITICAL;
        }

        void relax(Limit limit) {
            limits.remove(limit);
        }

        /** Додає придатні питання за спаданням P, доки не виконається умова. */
        void add(Predicate<Candidate> filter, BooleanSupplier done) {
            for (Candidate question : ordered) {
                if (done.getAsBoolean()) {
                    return;
                }
                if (filter.test(question) && !chosen.contains(question) && fitsLimits(question)) {
                    choose(question);
                }
            }
        }

        private boolean fitsLimits(Candidate question) {
            return limits.stream().allMatch(limit -> switch (limit) {
                case WEAK_SHARE -> question.weakTopic()
                        ? weak < weakQuota
                        : chosen.size() - weak < params.questionCount() - weakQuota;
                case DIFFICULTY -> perLevel.getOrDefault(level(question), 0) < SelectionLimits.MAX_SAME_DIFFICULTY;
                case TOPIC -> perTopic.getOrDefault(question.topicId(), 0) < params.maxPerTopic();
                case CRITICAL -> !question.critical() || critical < SelectionLimits.MAX_CRITICAL;
                case RECENT -> !question.recent();
            });
        }

        private void choose(Candidate question) {
            chosen.add(question);
            perTopic.merge(question.topicId(), 1, Integer::sum);
            perLevel.merge(level(question), 1, Integer::sum);
            if (question.weakTopic()) {
                weak++;
            }
            if (question.critical()) {
                critical++;
            }
        }
    }

    private static Level level(Candidate question) {
        if (question.difficulty() < SelectionLimits.MEDIUM_FROM) {
            return Level.EASY;
        }
        return question.difficulty() < SelectionLimits.HARD_FROM ? Level.MEDIUM : Level.HARD;
    }

    /** Випадкові питання блоку, за можливості з різних тем. Якщо питань замало, бере всі, що є. */
    private List<Candidate> pickFromBlock(List<Candidate> block) {
        List<Candidate> picked = new ArrayList<>();
        Set<Integer> usedTopics = new HashSet<>();

        while (picked.size() < Math.min(SelectionLimits.DIAGNOSTIC_PER_BLOCK, block.size())) {
            List<Candidate> pool = block.stream().filter(q -> !usedTopics.contains(q.topicId())).toList();
            if (pool.isEmpty()) {
                pool = block.stream().filter(q -> !picked.contains(q)).toList();
            }
            Candidate question = pool.get(random.nextInt(pool.size()));
            picked.add(question);
            usedTopics.add(question.topicId());
        }
        return picked;
    }

    /** На скільки питань набір відхиляється від складу за складністю і меж для критичних; 0 - усі умови виконано. */
    static int diagnosticDeviation(List<Candidate> set) {
        int easy = 0;
        int medium = 0;
        int hard = 0;
        int critical = 0;
        for (Candidate question : set) {
            switch (level(question)) {
                case EASY -> easy++;
                case MEDIUM -> medium++;
                case HARD -> hard++;
            }
            if (question.critical()) {
                critical++;
            }
        }

        return Math.abs(easy - SelectionLimits.DIAGNOSTIC_EASY)
                + Math.abs(medium - SelectionLimits.DIAGNOSTIC_MEDIUM)
                + Math.abs(hard - SelectionLimits.DIAGNOSTIC_HARD)
                + Math.max(0, SelectionLimits.MIN_CRITICAL - critical)
                + Math.max(0, critical - SelectionLimits.MAX_CRITICAL);
    }

    /** Перемішує питання, щоб теми не йшли підряд, і нумерує їх з 1. */
    private List<SelectedQuestion> shuffled(Collection<Candidate> questions, Function<Candidate, Source> source) {
        List<Candidate> mixed = new ArrayList<>(questions);
        Collections.shuffle(mixed, random);

        List<SelectedQuestion> test = new ArrayList<>();
        for (Candidate question : mixed) {
            test.add(new SelectedQuestion(question, test.size() + 1, source.apply(question)));
        }
        return test;
    }
}
