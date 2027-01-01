package com.redhat.cloud.notifications.connector.v2.http;

import com.redhat.cloud.notifications.connector.v2.ExceptionHandler;
import com.redhat.cloud.notifications.connector.v2.http.models.HandledHttpExceptionDetails;
import com.redhat.cloud.notifications.connector.v2.http.models.NotificationToConnectorHttp;
import io.netty.channel.ConnectTimeoutException;
import io.quarkus.logging.Log;
import io.smallrye.reactive.messaging.ce.IncomingCloudEventMetadata;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.ClientWebApplicationException;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.CONNECTION_REFUSED;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.CONNECTION_RESET;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.CONNECT_TIMEOUT;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.HTTP_3XX;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.HTTP_4XX;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.HTTP_5XX;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.SOCKET_TIMEOUT;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.SSL_HANDSHAKE;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.UNKNOWN_HOST;
import static com.redhat.cloud.notifications.connector.v2.http.HttpErrorType.UNSUPPORTED_SSL_MESSAGE;
import static jakarta.ws.rs.core.Response.Status.TOO_MANY_REQUESTS;
import static org.jboss.logging.Logger.Level.ERROR;

@ApplicationScoped
public class HttpExceptionHandler extends ExceptionHandler {

    private static final String HTTP_ERROR_LOG_MSG = "Message sending failed [orgId=%s, historyId=%s, targetUrl=%s, statusCode=%d, responseBody=%s]";

    @Inject
    HttpConnectorConfig connectorConfig;

    @Override
    protected HandledHttpExceptionDetails process(Throwable t, IncomingCloudEventMetadata<JsonObject> incomingCloudEvent) {
        HandledHttpExceptionDetails details = new HandledHttpExceptionDetails();
        // The Quarkus REST Client Reactive wraps network-level exceptions (DNS failures, SSL errors, timeouts)
        // in ProcessingException per the JAX-RS spec. Unwrap it to match the actual cause below.
        if (t instanceof ProcessingException && t.getCause() != null) {
            return process(t.getCause(), incomingCloudEvent);
        } else if (t instanceof ClientWebApplicationException e) {
            String responseBody = null;
            int statusCode;
            try (Response response = e.getResponse()) {
                statusCode = response.getStatus();
                try {
                    responseBody = response.readEntity(String.class);
                    if (responseBody != null) {
                        responseBody = responseBody.substring(0, Math.min(responseBody.length(), 1000));
                    }
                } catch (Exception ex) {
                    Log.debugf(ex, "Failed to read HTTP error response body");
                }
            }
            details = manageReturnedStatusCode(incomingCloudEvent, statusCode, responseBody);
            details.responseBody = responseBody;
        } else if (t instanceof ConnectTimeoutException) {
            details.httpErrorType = CONNECT_TIMEOUT;
        } else if (t instanceof SocketTimeoutException) {
            details.httpErrorType = SOCKET_TIMEOUT;
        } else if (t instanceof ConnectException) {
            details.httpErrorType = CONNECTION_REFUSED;
        } else if (t instanceof SocketException se && se.getMessage() != null && se.getMessage().toLowerCase().contains("connection reset")) {
            details.httpErrorType = CONNECTION_RESET;
        } else if (t instanceof SSLHandshakeException) {
            details.httpErrorType = SSL_HANDSHAKE;
        } else if (t instanceof UnknownHostException) {
            details.httpErrorType = UNKNOWN_HOST;
        } else if (t instanceof SSLException) {
            details.httpErrorType = UNSUPPORTED_SSL_MESSAGE;
        } else {
            logDefault(t, incomingCloudEvent);
        }
        NotificationToConnectorHttp notificationToConnector = incomingCloudEvent.getData().mapTo(NotificationToConnectorHttp.class);
        details.targetUrl = getTargetUrl(notificationToConnector);
        return details;
    }

    private HandledHttpExceptionDetails manageReturnedStatusCode(IncomingCloudEventMetadata<JsonObject> incomingCloudEvent, int statusCode, String responseBody) {
        HandledHttpExceptionDetails details = new HandledHttpExceptionDetails();
        details.httpStatusCode = statusCode;
        if (statusCode >= 300 && statusCode < 400) {
            details.httpErrorType = HTTP_3XX;
            logHttpError(connectorConfig.getServerErrorLogLevel(), statusCode, responseBody, incomingCloudEvent);
        } else if (statusCode >= 400 && statusCode < 500 && statusCode != TOO_MANY_REQUESTS.getStatusCode()) {
            details.httpErrorType = HTTP_4XX;
            logHttpError(connectorConfig.getClientErrorLogLevel(), statusCode, responseBody, incomingCloudEvent);
        } else if (statusCode == TOO_MANY_REQUESTS.getStatusCode() || statusCode >= 500) {
            details.httpErrorType = HTTP_5XX;
            logHttpError(connectorConfig.getServerErrorLogLevel(), statusCode, responseBody, incomingCloudEvent);
        } else {
            logHttpError(ERROR, statusCode, responseBody, incomingCloudEvent);
        }
        return details;
    }

    private void logHttpError(Logger.Level level, int statusCode, String responseBody, IncomingCloudEventMetadata<JsonObject> incomingCloudEvent) {
        NotificationToConnectorHttp notificationToConnector = incomingCloudEvent.getData().mapTo(NotificationToConnectorHttp.class);
        String targetUrl = getTargetUrl(notificationToConnector);
        Log.logf(
                level,
                HTTP_ERROR_LOG_MSG,
                notificationToConnector.getOrgId(),
                incomingCloudEvent.getId(),
                targetUrl,
                statusCode,
                responseBody
        );
    }

    private static String getTargetUrl(NotificationToConnectorHttp notificationToConnector) {
        String targetUrl = null;
        if (notificationToConnector.getEndpointProperties() != null) {
            targetUrl = notificationToConnector.getEndpointProperties().getTargetUrl();
        }
        return targetUrl;
    }
}
