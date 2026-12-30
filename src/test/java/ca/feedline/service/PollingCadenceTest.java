package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import ca.feedline.domain.FeedSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PollingCadenceTest {

    private PollCadence cadence;

    @BeforeEach
    void setUp() {
        FeedProperties config = new FeedProperties();
        config.getCadence().setFastSources(List.of("ForexLive", "Benzinga"));
        config.setSources(List.of(
                source("MarketPulse", "http://feeds.feedburner.com/oandamarketpulsefx", "daily"),
                source("RBA Media Releases", "https://www.rba.gov.au/rss/rss-cb-media-releases.xml",
                        "low-frequency-official"),
                source("ForexLive", "https://forexlive.com/feed", "daily")));
        SourceCategoryService categories = new SourceCategoryService();
        categories.init();
        ReleaseCalendarService calendar = new ReleaseCalendarService();
        calendar.init();
        cadence = new PollCadence(config, categories, calendar);
    }

    @Test
    void generalSourceSkippedBefore300SecondsAndPolledAfter() {
        FeedSource bbc = stored("BBC News World", "https://feeds.bbci.co.uk/news/world/rss.xml");
        Instant now = Instant.now();

        assertThat(cadence.intervalFor(bbc.getName(), bbc.getUrl())).isEqualTo(Duration.ofSeconds(300));

        bbc.setLastAttemptAt(now.minusSeconds(299));
        assertThat(cadence.isDue(bbc, now, false)).isFalse();

        bbc.setLastAttemptAt(now.minusSeconds(301));
        assertThat(cadence.isDue(bbc, now, false)).isTrue();
    }

    @Test
    void tradingSourcePolledAt60Seconds() {
        FeedSource bloomberg = stored("Bloomberg Markets", "https://feeds.bloomberg.com/markets/news.rss");
        Instant now = Instant.now();

        assertThat(cadence.intervalFor(bloomberg.getName(), bloomberg.getUrl())).isEqualTo(Duration.ofSeconds(60));

        bloomberg.setLastAttemptAt(now.minusSeconds(59));
        assertThat(cadence.isDue(bloomberg, now, false)).isFalse();

        bloomberg.setLastAttemptAt(now.minusSeconds(61));
        assertThat(cadence.isDue(bloomberg, now, false)).isTrue();

        FeedSource forexLive = stored("ForexLive", "https://forexlive.com/feed");
        assertThat(cadence.intervalFor(forexLive.getName(), forexLive.getUrl())).isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    void releaseCalendarOfficialStays60SecondsDespiteLowFrequencyClass() {
        FeedSource rba = stored("RBA Media Releases", "https://www.rba.gov.au/rss/rss-cb-media-releases.xml");
        assertThat(cadence.intervalFor(rba.getName(), rba.getUrl())).isEqualTo(Duration.ofSeconds(60));

        FeedSource marketPulse = stored("MarketPulse", "http://feeds.feedburner.com/oandamarketpulsefx");
        assertThat(cadence.intervalFor(marketPulse.getName(), marketPulse.getUrl())).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void startupCatchUpMakesEverySourceDueOnFirstCycle() {
        FeedSource bbc = stored("BBC News World", "https://feeds.bbci.co.uk/news/world/rss.xml");
        Instant now = Instant.now();
        bbc.setLastAttemptAt(now.minusSeconds(1));

        assertThat(cadence.isDue(bbc, now, true)).isTrue();
        assertThat(cadence.isDue(bbc, now, false)).isFalse();
    }

    @Test
    void jobsCategorySourcesUseGeneralInterval() {
        FeedSource wwr = stored("We Work Remotely", "https://weworkremotely.com/remote-jobs.rss");
        assertThat(cadence.intervalFor(wwr.getName(), wwr.getUrl())).isEqualTo(Duration.ofSeconds(300));

        FeedSource jobBank = stored("Canada Job Bank", "https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed");
        assertThat(cadence.intervalFor(jobBank.getName(), jobBank.getUrl())).isEqualTo(Duration.ofSeconds(300));

        FeedSource himalaya = stored("Himalaya", "https://himalayas.app/jobs/rss");
        assertThat(cadence.intervalFor(himalaya.getName(), himalaya.getUrl())).isEqualTo(Duration.ofSeconds(300));

        FeedSource jbRemote = stored("Canada Job Bank Remote",
                "https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?fskl=15141");
        assertThat(cadence.intervalFor(jbRemote.getName(), jbRemote.getUrl())).isEqualTo(Duration.ofSeconds(300));

        FeedSource jbOttawaRemote = stored("Canada Job Bank Ottawa Remote",
                "https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?mid=22409&fskl=15141");
        assertThat(cadence.intervalFor(jbOttawaRemote.getName(), jbOttawaRemote.getUrl())).isEqualTo(Duration.ofSeconds(300));
    }

    private static FeedProperties.Source source(String name, String url, String cadenceClass) {
        FeedProperties.Source source = new FeedProperties.Source(name, url);
        source.setCadenceClass(cadenceClass);
        return source;
    }

    private static FeedSource stored(String name, String url) {
        FeedSource source = new FeedSource(name, url);
        source.setId(1L);
        return source;
    }
}
