package drawer;

import com.redhat.cloud.notifications.ingress.Action;
import com.redhat.cloud.notifications.qute.templates.IntegrationType;
import com.redhat.cloud.notifications.qute.templates.TemplateDefinition;
import helpers.TestHelpers;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static com.redhat.cloud.notifications.qute.templates.mapping.Console.SCHEDULER_EXPORT_COMPLETE;
import static com.redhat.cloud.notifications.qute.templates.mapping.Console.SCHEDULER_JOB_FAILED;
import static com.redhat.cloud.notifications.qute.templates.mapping.Console.SCHEDULER_JOB_FAILED_PAUSED;
import static helpers.SchedulerTestHelpers.createSchedulerExportCompleteAction;
import static helpers.SchedulerTestHelpers.createSchedulerJobFailedAction;
import static helpers.SchedulerTestHelpers.createSchedulerJobFailedPausedAction;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class TestSchedulerTemplate {

    @Inject
    TestHelpers testHelpers;

    @Test
    void testRenderedTemplateExportComplete() {
        Action action = createSchedulerExportCompleteAction();
        String result = renderTemplate(SCHEDULER_EXPORT_COMPLETE, action);
        assertTrue(result.contains("The scheduled report"));
        assertTrue(result.contains("**[Test Export Job]"));
        assertTrue(result.contains("/scheduler/download/job-12345/run-11111?from=notifications&integration=drawer)**"));
        assertTrue(result.contains("has completed"));
    }

    @Test
    void testRenderedTemplateJobFailed() {
        Action action = createSchedulerJobFailedAction();
        String result = renderTemplate(SCHEDULER_JOB_FAILED, action);
        assertTrue(result.contains("The scheduled report"));
        assertTrue(result.contains("**[Test Failed Job]"));
        assertTrue(result.contains("has failed"));
        assertTrue(result.contains("[documentation](https://docs.redhat.com/en/documentation/red_hat_hybrid_cloud_console"));
    }

    @Test
    void testRenderedTemplateJobFailedPaused() {
        Action action = createSchedulerJobFailedPausedAction();
        String result = renderTemplate(SCHEDULER_JOB_FAILED_PAUSED, action);
        assertTrue(result.contains("The scheduled report"));
        assertTrue(result.contains("**[Test Paused Job]"));
        assertTrue(result.contains("has been paused to prevent"));
        assertTrue(result.contains("[documentation](https://docs.redhat.com/en/documentation/red_hat_hybrid_cloud_console"));
    }

    String renderTemplate(final String eventType, final Action action) {
        TemplateDefinition templateConfig = new TemplateDefinition(IntegrationType.DRAWER, "console", "scheduler", eventType);
        return testHelpers.renderTemplate(templateConfig, action);
    }
}
