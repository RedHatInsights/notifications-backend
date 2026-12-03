package email;

import com.redhat.cloud.notifications.ingress.Action;
import helpers.OcmTestHelpers;
import helpers.TestHelpers;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
public class TestPendoMessageOcm extends EmailTemplatesRendererHelper {

    private static final String CLUSTER_LIFECYCLE = "cluster-lifecycle";

    @Override
    protected String getBundle() {
        return "openshift";
    }

    @Override
    protected String getApp() {
        return "cluster-manager";
    }

    @Test
    public void testInstantEmailBody() {
        Action action = OcmTestHelpers.createOcmAction("Batcave", "OSD", "<b>Batmobile</b> need a revision", "Awesome subject");

        // No pendo type provided -> the pendo block must not be rendered.
        String result = generateEmailBody(CLUSTER_LIFECYCLE, action);
        commonValidations(result);
        assertFalse(result.contains(pendoMessages.generalTitle()));
        assertFalse(result.contains(pendoMessages.generalMessage()));

        // When a pendo type is supplied, the localized strings are resolved from the bundle.
        result = generateEmailBody(CLUSTER_LIFECYCLE, action, PENDO_TYPE_GENERAL, false);
        commonValidations(result);
        assertTrue(result.contains(pendoMessages.generalTitle()));
        assertTrue(result.contains(pendoMessages.generalMessage()));
    }

    private static void commonValidations(String result) {
        assertTrue(result.contains("Batmobile"));
        assertTrue(result.contains(TestHelpers.HCC_LOGO_TARGET));
    }
}
