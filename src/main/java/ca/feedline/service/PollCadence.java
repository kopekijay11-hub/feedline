package ca.feedline.service;

import ca.feedline.config.FeedProperties;
import ca.feedline.domain.FeedSource;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * Resolves how often a source should be polled.
 *
 * <p>The interval comes from {@code feed.cadence.*}. Precedence:
 * <ol>
 *   <li>configured live wires ({@code fast-sources}) keep the trading interval;</li>
 *   <li>release-calendar officials keep the trading interval;</li>
 *   <li>an explicit cadence class ({@code daily}, {@code low-frequency-official});</li>
 *   <li>the category mapping (Trading / Official Releases vs general).</li>
 * </ol>
 * Unmapped sources fall back to the trading interval, i.e. the previous
 * every-cycle behaviour.
 */
@Service
public class PollCadence {

    private final FeedProperties config;
    private final SourceCategoryService categories;
    private final ReleaseCalendarService releaseCalendar;

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring-injected configuration bean")
    public PollCadence(FeedProperties config, SourceCategoryService categories,
                       ReleaseCalendarService releaseCalendar) {
        this.config = config;
        this.categories = categories;
        this.releaseCalendar = releaseCalendar;
    }

    /**
     * A source is due when it has never been attempted, on the first cycle
     * after startup (catch-up), or when its interval has elapsed.
     */
    public boolean isDue(FeedSource source, Instant now, boolean firstCycle) {
        if (source == null) {
            return true;
        }
        if (firstCycle) {
            return true;
        }
        Instant lastAttempt = source.getLastAttemptAt();
        if (lastAttempt == null) {
            return true;
        }
        Duration interval = intervalFor(source.getName(), source.getUrl());
        return !lastAttempt.plus(interval).isAfter(now);
    }

    public Duration intervalFor(String sourceName, String sourceUrl) {
        FeedProperties.Cadence cadence = config.getCadence();
        FeedProperties.Source sourceConfig = findSource(sourceName, sourceUrl);
        String name = sourceName;
        if ((name == null || name.isBlank()) && sourceConfig != null) {
            name = sourceConfig.getName();
        }

        if (name != null && cadence.getFastSources().contains(name)) {
            return cadence.getTrading();
        }
        if (releaseCalendar.contains(name)) {
            return cadence.getReleaseCalendarOfficial();
        }
        if (sourceConfig != null && sourceConfig.hasDeclaredCadenceClass()) {
            String declared = normalize(sourceConfig.getCadenceClass());
            if ("lowfrequencyofficial".equals(declared) || "lowfrequency".equals(declared)) {
                return cadence.getLowFrequencyOfficial();
            }
            if ("daily".equals(declared)) {
                return cadence.getDaily();
            }
        }
        String category = categories.categoryForSourceName(name);
        if (category == null) {
            return cadence.getTrading();
        }
        if ("Trading".equalsIgnoreCase(category) || "Official Releases".equalsIgnoreCase(category)) {
            return cadence.getTrading();
        }
        return cadence.getGeneral();
    }

    private FeedProperties.Source findSource(String sourceName, String sourceUrl) {
        if (config.getSources() == null) {
            return null;
        }
        for (FeedProperties.Source source : config.getSources()) {
            if (source == null) {
                continue;
            }
            if (sourceUrl != null && sourceUrl.equals(source.getUrl())) {
                return source;
            }
            if (sourceName != null && sourceName.equals(source.getName())) {
                return source;
            }
        }
        return null;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
