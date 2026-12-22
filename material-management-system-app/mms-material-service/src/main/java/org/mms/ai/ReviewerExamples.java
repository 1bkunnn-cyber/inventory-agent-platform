package org.mms.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

record ReviewerExamples(String prefix, List<Rule> rules) {
    record Rule(List<String> keys, String example) {}
    static final String SUFFIX = "。检查所问对象、范围和数量。完整直接回答且无矛盾选充分，否则选不足。";

    static ReviewerExamples load() {
        try (var input = ReviewerExamples.class.getResourceAsStream("/reviewer-examples.json")) {
            return new ObjectMapper().readValue(input, ReviewerExamples.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    String select(String message) {
        String data = message.endsWith(SUFFIX)
                ? message.substring(0, message.length() - SUFFIX.length()) : message;
        for (var rule : rules) {
            if (rule.keys().isEmpty() || rule.keys().stream().anyMatch(data::contains)) {
                return prefix + rule.example();
            }
        }
        throw new IllegalStateException("missing fallback example");
    }
}
