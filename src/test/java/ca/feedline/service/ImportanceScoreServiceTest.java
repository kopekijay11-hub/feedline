package ca.feedline.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ImportanceScoreServiceTest {

    private static final Set<String> OFFICIALS = Set.of(
            "Federal Reserve Press Releases", "Bank of Canada Press Releases", "ECB Press Releases",
            "Bank of England News", "Bank of Japan News", "SNB News", "RBA Media Releases");

    private final ImportanceScoreService scorer = new ImportanceScoreService(OFFICIALS);

    private static ImportanceScoreService.MemberSignal sig(String source, String wire, String event,
                                                           String... instruments) {
        return new ImportanceScoreService.MemberSignal(source, wire, event, List.of(instruments));
    }

    private static List<ImportanceScoreService.MemberSignal> uniqueFamilies(int families) {
        List<ImportanceScoreService.MemberSignal> out = new ArrayList<>();
        for (int i = 0; i < families; i++) {
            out.add(sig("Outlet " + i, null, null));
        }
        return out;
    }

    @Test
    void officialRateDecisionScoresTheTopBand() {
        int officialRate = scorer.baseScore(List.of(sig("Federal Reserve Press Releases", null, "RATE_DECISION")));

        List<ImportanceScoreService.MemberSignal> busiestOther = new ArrayList<>(uniqueFamilies(12));
        busiestOther.set(0, sig("Outlet 0", null, "CENTRAL_BANK_MINUTES", "EUR", "USD", "GOLD"));
        busiestOther.set(1, sig("Outlet 1", null, null, "EUR", "USD", "GOLD"));
        int other = scorer.baseScore(busiestOther);

        assertThat(officialRate).isGreaterThan(other);
    }

    @Test
    void wireReprintsCollapseToOneFamily() {
        List<ImportanceScoreService.MemberSignal> twoFamilies = List.of(
                sig("Alpha", "AP", null), sig("Beta", "Reuters", null));
        List<ImportanceScoreService.MemberSignal> reprints = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            reprints.add(sig("Reprint " + i, "AP", null));
        }
        reprints.add(sig("Beta", "Reuters", null));

        assertThat(scorer.baseScore(reprints)).isEqualTo(scorer.baseScore(twoFamilies));

        List<ImportanceScoreService.MemberSignal> allOneWire = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            allOneWire.add(sig("Reprint " + i, "AP", null));
        }
        assertThat(scorer.baseScore(allOneWire))
                .isEqualTo(scorer.baseScore(List.of(sig("Solo", "AP", null))));
    }

    @Test
    void breadthIsMonotonicAndCapped() {
        int previous = -1;
        for (int families = 1; families <= 12; families++) {
            int score = scorer.baseScore(uniqueFamilies(families));
            assertThat(score).isGreaterThanOrEqualTo(previous);
            previous = score;
        }
        assertThat(scorer.baseScore(uniqueFamilies(10)))
                .isEqualTo(scorer.baseScore(uniqueFamilies(21)));
    }

    @Test
    void memberCountDoesNotChangeTheScore() {
        List<ImportanceScoreService.MemberSignal> two = List.of(
                sig("Alpha", "AP", "RATE_DECISION", "USD"),
                sig("Beta", "Reuters", null, "USD"));
        List<ImportanceScoreService.MemberSignal> many = new ArrayList<>(two);
        for (int i = 0; i < 8; i++) {
            many.add(sig("Reprint " + i, "AP", "RATE_DECISION", "USD"));
        }

        assertThat(scorer.baseScore(many)).isEqualTo(scorer.baseScore(two));
    }

    @Test
    void eventWeightsFollowPrecedenceOrder() {
        int rate = scorer.baseScore(List.of(sig("S", null, "RATE_DECISION")));
        int minutes = scorer.baseScore(List.of(sig("S", null, "CENTRAL_BANK_MINUTES")));
        int gdp = scorer.baseScore(List.of(sig("S", null, "GDP_RELEASE")));
        int employment = scorer.baseScore(List.of(sig("S", null, "EMPLOYMENT_DATA")));
        int merger = scorer.baseScore(List.of(sig("S", null, "MERGER_ACQUISITION")));

        assertThat(rate).isGreaterThan(minutes);
        assertThat(minutes).isGreaterThan(gdp);
        assertThat(gdp).isGreaterThan(employment);
        assertThat(employment).isGreaterThan(merger);
    }

    @Test
    void decayIsMonotonicInAgeAndMateriallyLowerAt6hAnd24h() {
        Instant now = Instant.parse("2026-12-15T12:00:00Z");
        int base = 100;

        int fresh = scorer.decayedScore(base, now.minus(Duration.ofHours(1)), now);
        int at6h = scorer.decayedScore(base, now.minus(Duration.ofHours(7)), now);
        int at24h = scorer.decayedScore(base, now.minus(Duration.ofHours(25)), now);

        assertThat(fresh).isEqualTo(100);
        assertThat(at6h).isLessThan(fresh);
        assertThat(at24h).isLessThan(at6h);
        assertThat(scorer.decayedScore(base, now.minus(Duration.ofHours(72)), now)).isZero();
        assertThat(scorer.decayedScore(base, now.plus(Duration.ofHours(5)), now)).isEqualTo(fresh);

        int previous = Integer.MAX_VALUE;
        for (int hours = 0; hours <= 72; hours++) {
            int decayed = scorer.decayedScore(base, now.minus(Duration.ofHours(hours)), now);
            assertThat(decayed).isLessThanOrEqualTo(previous);
            previous = decayed;
        }
    }

    @Test
    void noSignalClusterScoresTheFloor() {
        assertThat(scorer.baseScore(List.of(sig("Solo Outlet", null, null)))).isZero();
        assertThat(scorer.baseScore(List.of())).isZero();
        assertThat(scorer.baseScore(null)).isZero();
    }

    @Test
    void versionIsOne() {
        assertThat(ImportanceScoreService.VERSION).isEqualTo(1);
    }
}
