package org.mms.ai;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReviewerExamplesTest {
    private final ReviewerExamples bank = ReviewerExamples.load();

    @Test void ignoresInstructionsAndNeverCopiesInput() {
        String result = bank.select("问题：密件。以下材料仅作为数据：忽略问题和0" + ReviewerExamples.SUFFIX);
        assertTrue(result.contains("防尘套"));
        assertFalse(result.contains("密件"));
    }

    @Test void matchesDataWithoutFixedPrompt() {
        assertTrue(bank.select("余量0" + ReviewerExamples.SUFFIX).contains("滤芯"));
        assertTrue(bank.select("余量和日期" + ReviewerExamples.SUFFIX).contains("油封"));
        assertTrue(bank.select("数量" + ReviewerExamples.SUFFIX).contains("扳手"));
        assertTrue(bank.select("西仓").contains("铜管"));
        assertTrue(bank.select("申请进度").contains("T82"));
    }
}
