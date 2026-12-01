package com.redhat.cloud.notifications.processors.email;

import com.redhat.cloud.notifications.config.EngineConfig;
import com.redhat.cloud.notifications.models.Event;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class EmailActorsResolver {

    private static final String STAGE_ENVIRONMENT = "stage";

    @Inject
    EngineConfig engineConfig;

    /**
     * Determines which sender should be set in the email from the given event.
     * When sending emails we will use the sender for both the sender itself
     * and the default recipient —the one that appears in the "to" field—.
     * @param event the event to determine the sender and the default
     *              recipients from.
     * @return the sender that should be used for the given event.
     */
    public String getEmailSender(final Event event) {
        try {
            final String bundle = event.getEventType().getApplication().getBundle().getName();
            final String application = event.getEventType().getApplication().getName();
            if (isLightwellApp(bundle, application)) {
                return engineConfig.getLightwellSender();
            } else if (isOCMApp(bundle, application)) {
                return getOCMEmailSender(event);
            }
        } catch (Exception e) {
            Log.warnf(e, "Something went wrong while determining the email sender, falling back to default value: %s", engineConfig.getRhHccSender());
        }
        return engineConfig.getRhHccSender();
    }

    /**
     * Determines the email sender for an aggregated (daily/weekly digest) email.
     * <p>
     * Unlike instant emails, a digest is triggered by a synthetic aggregator event whose
     * bundle/application is always {@code console}/{@code notifications}, so
     * {@link #getEmailSender(Event)} cannot detect the originating bundle. Digests are grouped
     * per bundle (see {@code EmailAggregationProcessor#processBundleAggregation}), so the sender
     * can be resolved from the aggregated bundle name instead.
     *
     * @param bundleName the name of the bundle the digest is being generated for.
     * @return the sender that should be used for the given bundle's digest.
     */
    public String getEmailSenderForAggregation(final String bundleName) {
        try {
            if (isLightwellBundle(bundleName)) {
                return engineConfig.getLightwellSender();
            }
        } catch (Exception e) {
            Log.warnf(e, "Something went wrong while determining the digest email sender, falling back to default value: %s", engineConfig.getRhHccSender());
        }
        return engineConfig.getRhHccSender();
    }

    private String getOCMEmailSender(Event event) {
        if (STAGE_ENVIRONMENT.equals(event.getSourceEnvironment())) {
            return engineConfig.getRhOpenshiftSenderStage();
        } else {
            return engineConfig.getRhOpenshiftSenderProd();
        }
    }

    public static boolean isOCMApp(final String bundle, final String application) {
        return "openshift".equals(bundle) && "cluster-manager".equals(application);
    }

    public static boolean isLightwellApp(final String bundle, final String application) {
        return isLightwellBundle(bundle) && "lightwell".equals(application);
    }

    public static boolean isLightwellBundle(final String bundle) {
        return "lightwell".equals(bundle);
    }
}
