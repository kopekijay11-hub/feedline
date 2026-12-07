package ca.feedline.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

class EventTypeLabelledFixtureTest {

    @Test
    void fixturePrecisionAndRecallMeetGate() throws Exception {
        EventTypeRulesService rulesService = new EventTypeRulesService();
        rulesService.init();
        EventTypeClassificationService classifier = new EventTypeClassificationService(rulesService);

        List<FixtureRow> rows = loadFixture();
        assertThat(rows).hasSize(200);

        int tp = 0;
        int fp = 0;
        int fn = 0;
        Map<String, Map<String, Integer>> confusion = new TreeMap<>();
        List<String> falsePositives = new ArrayList<>();
        List<String> falseNegatives = new ArrayList<>();

        for (FixtureRow row : rows) {
            String predicted = classifier.classify(row.title, row.summary);
            String expected = row.expected == null ? "" : row.expected.trim();

            record(confusion, predicted, expected);

            boolean predictedNone = predicted == null || predicted.isEmpty();
            boolean expectedNone = expected.isEmpty();

            if (!predictedNone && predicted.equals(expected)) {
                tp++;
            } else if (!predictedNone && !expectedNone) {
                // wrong type: one FP (predicted) and one FN (expected)
                fp++;
                fn++;
                falsePositives.add(row.id + " predicted=" + predicted + " expected=" + expected + " :: " + safe(row.title));
                falseNegatives.add(row.id + " predicted=" + predicted + " expected=" + expected + " :: " + safe(row.title));
            } else if (!predictedNone && expectedNone) {
                fp++;
                falsePositives.add(row.id + " predicted=" + predicted + " expected=NONE :: " + safe(row.title));
            } else if (predictedNone && !expectedNone) {
                fn++;
                falseNegatives.add(row.id + " predicted=NONE expected=" + expected + " :: " + safe(row.title));
            }
            // both none -> true negative, no count
        }

        double precision = (tp + fp) == 0 ? 1.0d : ((double) tp / (double) (tp + fp));
        double recall = (tp + fn) == 0 ? 1.0d : ((double) tp / (double) (tp + fn));

        String message = "event-type fixture gate failed"
                + " tp=" + tp + " fp=" + fp + " fn=" + fn
                + " precision=" + precision + " recall=" + recall
                + " confusion=" + formatConfusion(confusion)
                + " falsePositives=" + falsePositives
                + " falseNegatives=" + falseNegatives;

        assertThat(precision).as(message).isGreaterThanOrEqualTo(0.85d);
        assertThat(recall).as(message).isGreaterThanOrEqualTo(0.70d);
    }

    private static void record(Map<String, Map<String, Integer>> confusion, String predicted, String expected) {
        String p = (predicted == null || predicted.isEmpty()) ? "NONE" : predicted;
        String e = (expected == null || expected.isEmpty()) ? "NONE" : expected;
        confusion.computeIfAbsent(p, k -> new TreeMap<>()).merge(e, 1, Integer::sum);
    }

    private static String formatConfusion(Map<String, Map<String, Integer>> confusion) {
        // collect all labels
        TreeSet<String> labels = new TreeSet<>();
        labels.add("NONE");
        for (Map.Entry<String, Map<String, Integer>> e : confusion.entrySet()) {
            labels.add(e.getKey());
            labels.addAll(e.getValue().keySet());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("labels=").append(labels).append(" matrix={");
        boolean firstRow = true;
        for (String p : labels) {
            Map<String, Integer> row = confusion.get(p);
            if (row == null || row.isEmpty()) {
                continue;
            }
            if (!firstRow) sb.append(", ");
            firstRow = false;
            sb.append(p).append("->{");
            boolean first = true;
            for (String e : labels) {
                Integer v = row.get(e);
                if (v == null || v == 0) continue;
                if (!first) sb.append(", ");
                first = false;
                sb.append(e).append("=").append(v);
            }
            sb.append("}");
        }
        sb.append("}");
        return sb.toString();
    }

    private static List<FixtureRow> loadFixture() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream is = EventTypeLabelledFixtureTest.class.getClassLoader()
                .getResourceAsStream("event-type-fixture-200.json")) {
            assertThat(is).as("event-type-fixture-200.json must be on test classpath").isNotNull();
            return mapper.readValue(is, new TypeReference<List<FixtureRow>>() { });
        }
    }

    private static String safe(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    static class FixtureRow {
        public long id;
        public String source;
        public String title;
        public String summary;
        public String expected;
    }
}
