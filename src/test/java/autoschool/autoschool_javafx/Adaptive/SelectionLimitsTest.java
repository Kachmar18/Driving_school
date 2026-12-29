package autoschool.autoschool_javafx.Adaptive;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SelectionLimitsTest {

    private static final int BLOCKS = 10;

    @Test
    void diagnosticDifficultyMixCoversAllBlocks() {
        int byDifficulty = SelectionLimits.DIAGNOSTIC_EASY
                + SelectionLimits.DIAGNOSTIC_MEDIUM
                + SelectionLimits.DIAGNOSTIC_HARD;

        assertEquals(20, byDifficulty);
        assertEquals(byDifficulty, BLOCKS * SelectionLimits.DIAGNOSTIC_PER_BLOCK);
    }
}
