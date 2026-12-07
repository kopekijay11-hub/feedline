package ca.feedline.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

class InstrumentLabelledFixtureTest {

    @Test
    void fixturePrecisionAndRecallMeetGate() throws Exception {
        InstrumentAliasService aliasService = new InstrumentAliasService();
        aliasService.init();
        InstrumentExtractionService extractor = new InstrumentExtractionService(aliasService);

        List<FixtureRow> rows = loadFixture();
        assertThat(rows).hasSize(200);

        int tp = 0;
        int fp = 0;
        int fn = 0;
        Map<String, List<String>> falsePositives = new LinkedHashMap<>();
        Map<String, List<String>> falseNegatives = new LinkedHashMap<>();

        for (FixtureRow row : rows) {
            Set<String> predicted = new TreeSet<>(extractor.extract(row.title, row.summary));
            Set<String> expected = new TreeSet<>(row.expected == null ? List.of() : row.expected);

            Set<String> fpSet = new TreeSet<>(predicted);
            fpSet.removeAll(expected);
            Set<String> fnSet = new TreeSet<>(expected);
            fnSet.removeAll(predicted);
            Set<String> tpSet = new TreeSet<>(predicted);
            tpSet.retainAll(expected);

            tp += tpSet.size();
            fp += fpSet.size();
            fn += fnSet.size();

            for (String sym : fpSet) {
                falsePositives.computeIfAbsent(sym, k -> new ArrayList<>())
                        .add(row.id + " :: " + safe(row.title));
            }
            for (String sym : fnSet) {
                falseNegatives.computeIfAbsent(sym, k -> new ArrayList<>())
                        .add(row.id + " :: " + safe(row.title));
            }
        }

        double precision = (tp + fp) == 0 ? 1.0d : ((double) tp / (double) (tp + fp));
        double recall = (tp + fn) == 0 ? 1.0d : ((double) tp / (double) (tp + fn));

        String message = "instrument fixture gate failed"
                + " tp=" + tp + " fp=" + fp + " fn=" + fn
                + " precision=" + precision + " recall=" + recall
                + " falsePositives=" + falsePositives
                + " falseNegatives=" + falseNegatives;

        assertThat(precision).as(message).isGreaterThanOrEqualTo(0.90d);
        assertThat(recall).as(message).isGreaterThanOrEqualTo(0.70d);
    }

    private static List<FixtureRow> loadFixture() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream is = InstrumentLabelledFixtureTest.class.getClassLoader()
                .getResourceAsStream("instrument-fixture-200.json")) {
            assertThat(is).as("instrument-fixture-200.json must be on test classpath").isNotNull();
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
        public List<String> expected;
    }
}
