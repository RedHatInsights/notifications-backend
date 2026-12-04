package email;

import com.redhat.cloud.notifications.ingress.Action;
import helpers.PatchTestHelpers;
import helpers.TestHelpers;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
public class TestPendoMessage extends EmailTemplatesRendererHelper {

    private static final String EVENT_TYPE_NAME = "new-advisory";

    @Override
    protected String getApp() {
        return "patch";
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    public void testInstantEmailBody(boolean useBetaTemplate) {
        Action action = PatchTestHelpers.createPatchAction();

        // No pendo type provided -> the pendo block must not be rendered.
        String result = generateEmailBody(EVENT_TYPE_NAME, action, useBetaTemplate);
        commonValidations(result);
        assertFalse(result.contains(pendoMessages.generalTitle()));
        assertFalse(result.contains(pendoMessages.generalMessage()));

        // GENERAL pendo type -> the localized general pendo strings are resolved from the bundle.
        result = generateEmailBody(EVENT_TYPE_NAME, action, PENDO_TYPE_GENERAL, false, useBetaTemplate);
        commonValidations(result);
        assertTrue(result.contains(pendoMessages.generalTitle()));
        assertTrue(result.contains(pendoMessages.generalMessage()));
        assertTrue(result.contains(pendoMessages.generalLinkLabel()));
        assertTrue(result.contains(environment.url() + "/settings/integrations"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    public void testInstantEmailBodyOutage(boolean useBetaTemplate) {
        Action action = PatchTestHelpers.createPatchAction();

        // OUTAGE pendo type -> the localized outage pendo strings are resolved from the bundle.
        String result = generateEmailBody(EVENT_TYPE_NAME, action, PENDO_TYPE_OUTAGE, false, useBetaTemplate);
        commonValidations(result);
        assertTrue(result.contains(pendoMessages.outageTitle()));
        assertTrue(result.contains(pendoMessages.outageMessage()));
        // The outage variant must not include the general message nor the "go to integrations" link.
        assertFalse(result.contains(pendoMessages.generalMessage()));
    }

    @Test
    public void testInstantEmailBodyFrenchLocale() {
        Action action = PatchTestHelpers.createPatchAction();

        // Rendering in French must resolve the pendo strings from pendo_fr.properties.
        String result = generateEmailBody(EVENT_TYPE_NAME, action, PENDO_TYPE_GENERAL, false, Locale.FRENCH);
        commonValidations(result);
        assertTrue(result.contains("Le saviez-vous ?"));
        assertFalse(result.contains(pendoMessages.generalTitle()), "English pendo title must not appear in the French email");

        // The outage variant is translated too.
        result = generateEmailBody(EVENT_TYPE_NAME, action, PENDO_TYPE_OUTAGE, false, Locale.FRENCH);
        commonValidations(result);
        assertTrue(result.contains("Avis d'interruption de service"));
    }

    private static void commonValidations(String result) {
        assertTrue(result.contains("name 1"));
        assertTrue(result.contains("synopsis 2"));
        assertTrue(result.contains(TestHelpers.HCC_LOGO_TARGET));
    }
}
