package ca.feedline.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

class ResourceLoadWarningTest {

    @Test
    void missingOrUnreadableResourcesLogWarnAndFallBackToEmpty() {
        Logger categoryLogger = (Logger) LoggerFactory.getLogger(SourceCategoryService.class);
        Logger calendarLogger = (Logger) LoggerFactory.getLogger(ReleaseCalendarService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        categoryLogger.addAppender(appender);
        calendarLogger.addAppender(appender);
        try {
            SourceCategoryService categories = new SourceCategoryService();
            categories.load(null);
            categories.load(brokenStream());

            ReleaseCalendarService calendar = new ReleaseCalendarService();
            calendar.load(null);
            calendar.load(brokenStream());

            assertThat(categories.categoryForSourceName("BBC News World")).isNull();
            assertThat(calendar.contains("Federal Reserve Press Releases")).isFalse();
            assertThat(appender.list).hasSize(4);
            assertThat(appender.list).allSatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).contains("static/");
            });
        } finally {
            categoryLogger.detachAppender(appender);
            calendarLogger.detachAppender(appender);
            appender.stop();
        }
    }

    private InputStream brokenStream() {
        return new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("boom");
            }
        };
    }
}
