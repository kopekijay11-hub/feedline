package ca.feedline;

import ca.feedline.service.SearchQueryBuilder;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SearchQueryBuilderTest {

    @Test
    void expandsTopicTerms() {
        String tsq = SearchQueryBuilder.build("sports",
                Map.of("sports", List.of("hockey", "nhl")));
        assertThat(tsq).contains("sports");
        assertThat(tsq).contains("hockey");
        assertThat(tsq).contains("nhl:*");
    }

    @Test
    void prefixVariantsPresent() {
        assertThat(SearchQueryBuilder.build("weather", Map.of()))
                .isEqualTo("weather | weather:*");
    }

    @Test
    void sanitizesOperators() {
        String tsq = SearchQueryBuilder.build("a|b & hockey:!", Map.of());
        assertThat(tsq).contains("hockey");
        assertThat(tsq).doesNotContain("&");
        assertThat(tsq).doesNotContain("!");
    }

    @Test
    void blankReturnsNull() {
        assertThat(SearchQueryBuilder.build("  ", Map.of())).isNull();
        assertThat(SearchQueryBuilder.build(null, Map.of())).isNull();
        assertThat(SearchQueryBuilder.build("a b", Map.of())).isNull();
    }
}
