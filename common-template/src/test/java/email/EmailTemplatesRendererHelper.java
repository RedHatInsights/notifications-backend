package email;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.redhat.cloud.notifications.ingress.Action;
import com.redhat.cloud.notifications.qute.templates.IntegrationType;
import com.redhat.cloud.notifications.qute.templates.TemplateDefinition;
import com.redhat.cloud.notifications.qute.templates.TemplateService;
import com.redhat.cloud.notifications.qute.templates.i18n.PendoMessages;
import email.pojo.DailyDigestSection;
import email.pojo.Environment;
import io.quarkus.logging.Log;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.Mailer;
import io.quarkus.test.junit.mockito.InjectSpy;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static helpers.TestHelpers.DEFAULT_ORG_ID;
import static org.mockito.Mockito.when;

public abstract class EmailTemplatesRendererHelper {

    protected static final String BUNDLE_RHEL = "rhel";

    protected static final String COMMON_SECURED_LABEL_CHECK = "common template for secured env";

    // Pendo message types (must match PendoMessageType.name() in the engine and the literals used in the templates).
    protected static final String PENDO_TYPE_GENERAL = "GENERAL";
    protected static final String PENDO_TYPE_OUTAGE = "OUTAGE";

    private static final boolean SHOULD_WRITE_ON_FILE_FOR_DEBUG = true;
    private static final boolean SHOULD_SEND_EMAIL_FOR_DEBUG = false;

    private static final String SEND_EMAIL_TO = "test.email@replace.me";

    ObjectMapper objectMapper = new ObjectMapper();

    @Inject
    Mailer mailer;

    @InjectSpy
    Environment environment;

    @InjectSpy
    protected TemplateService templateService;

    @Inject
    protected PendoMessages pendoMessages;

    protected String eventTypeDisplayName;

    @BeforeEach
    protected void initData() {
        when(templateService.isSecuredEmailTemplatesEnabled()).thenReturn(useSecuredTemplates());
        templateService.init();
    }

    @AfterEach
    protected void afterEach() {
        when(templateService.isSecuredEmailTemplatesEnabled()).thenReturn(false);
        templateService.init();
    }

    protected String generateEmailSubject(String eventTypeStr, Action action) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_TITLE, getBundle(), getApp(), eventTypeStr);
        return generateEmail(templateDefinition, action, null);
    }

    protected String generateEmailSubject(String eventTypeStr, Action action, Locale locale) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_TITLE, getBundle(), getApp(), eventTypeStr);
        return generateEmail(templateDefinition, action, null, false, locale);
    }

    protected String generateEmailBody(String eventTypeStr, Action action, boolean useBetaTemplate) {
        return generateEmailBody(eventTypeStr, action, null, false, useBetaTemplate);
    }

    protected String generateEmailBody(String eventTypeStr, Action action) {
        return generateEmailBody(eventTypeStr, action, null, false);
    }

    protected String generateEmailBody(String eventTypeStr, Action action, Locale locale) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_BODY, getBundle(), getApp(), eventTypeStr);
        return generateEmail(templateDefinition, action, null, false, locale);
    }

    protected String generateEmailBody(String eventTypeStr, Action action, boolean ignoreUserPreferences, Locale locale) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_BODY, getBundle(), getApp(), eventTypeStr);
        return generateEmail(templateDefinition, action, null, ignoreUserPreferences, locale);
    }

    /*
     * The following overloads render with a Map-shaped action, reproducing the production path where
     * EmailMessageHandler passes the raw eventData map (not an ingress.Action) as the action.
     */

    protected String generateEmailBody(String eventTypeStr, Map<String, Object> mapAction, boolean useBetaTemplate) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_BODY, getBundle(), getApp(), eventTypeStr, useBetaTemplate);
        return generateEmail(templateDefinition, mapAction, null, false);
    }

    protected String generateEmailBody(String eventTypeStr, Map<String, Object> mapAction, Locale locale) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_BODY, getBundle(), getApp(), eventTypeStr);
        return generateEmail(templateDefinition, mapAction, null, false, locale);
    }

    protected String generateEmailBody(String eventTypeStr, Map<String, Object> mapAction, boolean ignoreUserPreferences, Locale locale) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_BODY, getBundle(), getApp(), eventTypeStr);
        return generateEmail(templateDefinition, mapAction, null, ignoreUserPreferences, locale);
    }

    protected String generateEmailBody(String eventTypeStr, Action event, String pendoType, boolean ignoreUserPreferences, boolean useBetaTemplate) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_BODY, getBundle(), getApp(), eventTypeStr, useBetaTemplate);
        return generateEmail(templateDefinition, event, pendoType, ignoreUserPreferences);
    }

    protected String generateEmailBody(String eventTypeStr, Action event, String pendoType, boolean ignoreUserPreferences) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_BODY, getBundle(), getApp(), eventTypeStr);
        return generateEmail(templateDefinition, event, pendoType, ignoreUserPreferences);
    }

    protected String generateEmailBody(String eventTypeStr, Action event, String pendoType, boolean ignoreUserPreferences, Locale locale) {
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_BODY, getBundle(), getApp(), eventTypeStr);
        return generateEmail(templateDefinition, event, pendoType, ignoreUserPreferences, locale);
    }

    protected String generateDailyAggregatedEmailBody(String jsonContext) throws JsonProcessingException {
        return generateDailyAggregatedEmailBody(objectMapper.readValue(jsonContext, new TypeReference<Map<String, Object>>() { }), false);
    }

    protected String generateDailyAggregatedEmailBody(String jsonContext, boolean useBetaTemplate) throws JsonProcessingException {
        return generateDailyAggregatedEmailBody(objectMapper.readValue(jsonContext, new TypeReference<Map<String, Object>>() { }), useBetaTemplate);
    }

    protected String generateDailyAggregatedEmailBody(Map<String, Object> context, boolean useBetaTemplate) {
        return generateAggregatedEmailBody(context, null, IntegrationType.EMAIL_DAILY_DIGEST_BODY, useBetaTemplate);
    }

    protected String generateAggregatedEmailBody(Map<String, Object> originalContext, String pendoType, IntegrationType integrationType, boolean useBetaTemplate) {
        TemplateDefinition templateDefinition = new TemplateDefinition(integrationType, getBundle(), getApp(), null, useBetaTemplate);
        Map<String, Object> context = new HashMap<>(originalContext); // to patch immutable maps from individual test cases
        context.put("application", getApp());

        String applicationSectionResult = generateEmailFromContextMap(templateDefinition, context, pendoType);
        String titleData = applicationSectionResult.split("<!-- Body section -->")[0];
        // Some application daily template such as Inventory can contain several sections
        // each section have a "Jump to details" link that have to be added in the top of aggregated daily digest email
        String[] sections = titleData.split("<!-- next section -->");

        DailyDigestSection dailyDigestSection = new DailyDigestSection(
            applicationSectionResult.split("<!-- Body section -->")[1],
            Arrays.stream(sections).filter(e -> !e.isBlank()).toList());

        Map<String, Object> mapData = Map.of("title", "Daily digest - Red Hat Enterprise Linux", "items", List.of(dailyDigestSection), "orgId", DEFAULT_ORG_ID);
        TemplateDefinition globalDailyTemplateDefinition = new TemplateDefinition(IntegrationType.EMAIL_DAILY_DIGEST_BUNDLE_AGGREGATION_BODY, null, null, null, useBetaTemplate);
        return generateEmailFromContextMap(globalDailyTemplateDefinition, mapData, pendoType);
    }

    protected String generateDailyAggregatedEmailBody(Action action, boolean useBetaTemplate) {
        return generateDailyAggregatedEmailBody(templateService.convertActionToContextMap(action), useBetaTemplate);
    }

    protected String generateEmail(TemplateDefinition templateDefinition, Action action, String pendoType) {
        return generateEmail(templateDefinition, action, pendoType, false);
    }

    protected String generateEmail(TemplateDefinition templateDefinition, Object action, String pendoType, boolean ignoreUserPreferences, Locale locale) {
        Map<String, Object> additionalContext = new HashMap<>();
        additionalContext.put("environment", environment);
        additionalContext.put("pendo_type", pendoType);
        additionalContext.put("ignore_user_preferences", ignoreUserPreferences);
        additionalContext.put("action", action);
        additionalContext.put("source", getSourceEntry());

        String result = templateService.renderTemplateWithCustomDataMap(templateDefinition, additionalContext, locale);
        writeOrSendEmailTemplate(result, templateService.getTemplateId(templateDefinition) + ".html");
        return result;
    }

    protected String generateEmail(TemplateDefinition templateDefinition, Object action, String pendoType, boolean ignoreUserPreferences) {
        Map<String, Object> additionalContext = new HashMap<>();
        additionalContext.put("environment", environment);
        additionalContext.put("pendo_type", pendoType);
        additionalContext.put("ignore_user_preferences", ignoreUserPreferences);
        additionalContext.put("action", action);
        additionalContext.put("source", getSourceEntry());

        String result = templateService.renderTemplateWithCustomDataMap(templateDefinition, additionalContext);
        writeOrSendEmailTemplate(result, templateService.getTemplateId(templateDefinition) + ".html");
        return result;
    }

    protected String generateEmailFromContextMap(TemplateDefinition templateDefinition, Map<String, Object> context, String pendoType) {
        Map<String, Object> action =  Map.of("context", context, "bundle", getBundle(), "timestamp", LocalDateTime.now());

        Map<String, Object> additionalContext = new HashMap<>();
        additionalContext.put("environment", environment);
        additionalContext.put("pendo_type", pendoType);
        additionalContext.put("ignore_user_preferences", false);
        additionalContext.put("action", action);

        String result = templateService.renderTemplateWithCustomDataMap(templateDefinition, additionalContext);

        writeOrSendEmailTemplate(result, templateService.getTemplateId(templateDefinition) + ".html");

        return result;
    }

    private JsonObject getSourceEntry() {
        // JSON property names' definition.
        final String APPLICATION = "application";
        final String BUNDLE = "bundle";
        final String DISPLAY_NAME = "display_name";
        final String EVENT_TYPE = "event_type";

        final JsonObject source = new JsonObject();

        final JsonObject sourceAppDisplayName = new JsonObject();
        sourceAppDisplayName.put(DISPLAY_NAME, getAppDisplayName());
        source.put(APPLICATION, sourceAppDisplayName);

        final JsonObject sourceBundleDisplayName = new JsonObject();
        sourceBundleDisplayName.put(DISPLAY_NAME, getBundleDisplayName());
        source.put(BUNDLE, sourceBundleDisplayName);

        final JsonObject sourceEventTypeDisplayName = new JsonObject();
        sourceEventTypeDisplayName.put(DISPLAY_NAME, eventTypeDisplayName);
        source.put(EVENT_TYPE, sourceEventTypeDisplayName);

        return source;
    }

    private void addItem(Map<String, DailyDigestSection> dataMap, String applicationName, String payload) {
        String titleData = payload.split("<!-- Body section -->")[0];
        String[] sections = titleData.split("<!-- next section -->");

        dataMap.put(applicationName,
            new DailyDigestSection(payload.split("<!-- Body section -->")[1], Arrays.stream(sections)
                .filter(e -> !e.isBlank()).toList()));
    }

    protected void generateDailyAggregatedEmailBody(String jsonContext, String app, Map<String, DailyDigestSection> dataMap, boolean useBetaVersion) throws JsonProcessingException {
        generateDailyAggregatedEmailBody(
                objectMapper.readValue(jsonContext, new TypeReference<Map<String, Object>>() { }),
                app,
                dataMap,
                useBetaVersion);
    }

    protected void generateWeeklyAggregatedEmailBody(Map<String, Object> context, String app, Map<String, DailyDigestSection> dataMap, boolean useBetaVersion) {
        context.put("application", app);
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_WEEKLY_DIGEST_BODY, getBundle(), app, null, useBetaVersion);

        addItem(dataMap, app, generateEmailFromContextMap(templateDefinition, context, null));
    }

    protected void generateDailyAggregatedEmailBody(Map<String, Object> context, String app, Map<String, DailyDigestSection> dataMap, boolean useBetaVersion) {
        context.put("application", app);
        TemplateDefinition templateDefinition = new TemplateDefinition(IntegrationType.EMAIL_DAILY_DIGEST_BODY, getBundle(), app, null, useBetaVersion);

        addItem(dataMap, app, generateEmailFromContextMap(templateDefinition, context, null));
    }

    protected String getBundle() {
        return BUNDLE_RHEL;
    }

    protected String getBundleDisplayName() {
        return "Red Hat Enterprise Linux";
    }

    protected String getAppDisplayName() {
        return null;
    }

    protected String getApp() {
        return null;
    }

    protected Boolean useSecuredTemplates() {
        return false;
    }

    protected void writeOrSendEmailTemplate(String result, String fileName) {
        if (SHOULD_WRITE_ON_FILE_FOR_DEBUG) {
            writeEmailTemplate(result, fileName + UUID.randomUUID() + ".html");
        }

        if (SHOULD_SEND_EMAIL_FOR_DEBUG) {
            Mail m = Mail.withHtml(SEND_EMAIL_TO,
                fileName,
                result
            );
            mailer.send(m);
        }
    }

    protected List<String> getUsedEventTypeNames() {
        return List.of();
    }

    public static void writeEmailTemplate(String result, String fileName) {
        final String TARGET_DIR = "target";
        try {
            String[] splitPath = fileName.split("/");
            String actualPath = TARGET_DIR;
            for (int part = 0; part < splitPath.length - 1; part++) {
                actualPath += "/" + splitPath[part];
            }
            Files.createDirectories(Paths.get(actualPath));
            Files.write(Paths.get(TARGET_DIR + "/" + fileName), result.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.error("An error occurred", e);
        }
    }
}
