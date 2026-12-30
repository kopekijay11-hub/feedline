package ca.feedline;

import ca.feedline.config.FeedProperties;
import ca.feedline.web.AdminTokenFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class AdminKeyWiringSeamTest {

    @Test
    void dockerComposeDeclaresFeedAdminApiKeyPassthrough() throws Exception {
        String compose = Files.readString(Path.of("docker-compose.yml"));
        assertThat(compose).contains("FEED_ADMIN_API_KEY:");
        assertThat(compose).contains("${FEED_ADMIN_API_KEY:-}");
    }

    @Test
    void gitignoreIgnoresDotEnv() throws Exception {
        String gitignore = Files.readString(Path.of(".gitignore"));
        boolean hasDotEnv = Arrays.stream(gitignore.split("\\R"))
                .map(String::trim)
                .anyMatch(".env"::equals);
        assertThat(hasDotEnv).isTrue();
    }

    @Test
    void applicationYmlUsesEmptyDefaultForAdminApiKey() throws Exception {
        String yml = Files.readString(Path.of("src/main/resources/application.yml"));
        assertThat(yml).contains("api-key: ${FEED_ADMIN_API_KEY:}");
    }

    @Test
    void burnedDefaultTokenNeverAcceptedEvenIfConfigured() throws Exception {
        String burned = "feedline-admin-dev" + "-token";
        FeedProperties props = new FeedProperties();
        props.getAdmin().setEnabled(true);
        props.getAdmin().setApiKey(burned);

        AdminTokenFilter filter = new AdminTokenFilter(props);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/admin/outbox/stats");
        req.addHeader("X-Admin-Token", burned);
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    void startupLogReportsConfiguredYesOrNoWithoutLeakingKey(CapturedOutput output) throws Exception {
        String secret = "super-secret-unit-test-key";
        FeedProperties configuredProps = new FeedProperties();
        configuredProps.getAdmin().setEnabled(true);
        configuredProps.getAdmin().setApiKey(secret);
        AdminTokenFilter configuredFilter = new AdminTokenFilter(configuredProps);

        Method logMethod = AdminTokenFilter.class.getDeclaredMethod("logAdminKeyStatus");
        logMethod.setAccessible(true);
        logMethod.invoke(configuredFilter);

        FeedProperties unconfiguredProps = new FeedProperties();
        unconfiguredProps.getAdmin().setEnabled(true);
        unconfiguredProps.getAdmin().setApiKey("");
        AdminTokenFilter unconfiguredFilter = new AdminTokenFilter(unconfiguredProps);
        logMethod.invoke(unconfiguredFilter);

        String logs = output.getOut() + output.getErr();
        assertThat(logs).contains("Admin API key configured: yes");
        assertThat(logs).contains("Admin API key configured: no");
        assertThat(logs).doesNotContain(secret);
    }
}
