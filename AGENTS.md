# AGENTS.md

## Project Overview

Notifications Backend is a multi-module Quarkus (3.40.x) application that powers the Red Hat Hybrid Cloud Console notification system. It processes events from the platform, resolves recipients, renders templates, and delivers notifications through various channels (email, webhook, Slack, Microsoft Teams, PagerDuty, ServiceNow, Splunk, Google Chat, drawer). The codebase is Java 25, uses PostgreSQL with Flyway migrations, communicates over Kafka with CloudEvents, and deploys to OpenShift via Konflux/Tekton pipelines.

## Build and Test Commands

```sh
# Full build with checkstyle and tests (all modules)
./mvnw clean verify --no-transfer-progress

# Build a single deployable module and its dependencies
./mvnw clean verify -pl :notifications-backend -am --no-transfer-progress

# Build including the admin-console (React UI, only when admin-console/ changed)
./mvnw clean verify -Padmin-console -pl :checkstyle,:notifications-admin-console --no-transfer-progress

# Run a single test class
./mvnw test -pl :notifications-backend -Dtest=EndpointRepositoryTest --no-transfer-progress

# Skip tests (for quick compilation check)
./mvnw clean package -DskipTests --no-transfer-progress
```

Checkstyle runs during the `validate` phase and will fail the build on violations. Fix all checkstyle errors before pushing.

## Cross-Cutting Conventions

### Java and Jakarta EE

- Java 25 is required (enforced by maven-enforcer-plugin).
- Use `jakarta.*` packages, not `javax.*` (the project has fully migrated). The only `javax.*` imports still present are for `javax.annotation.Nullable` and JMX, which are not part of Jakarta EE.
- No Lombok. All classes use standard Java code.
- Use `io.quarkus.logging.Log` (static import) for logging, not `org.jboss.logging.Logger`. The entire backend uses the Quarkus static Log pattern.
- Use field injection with `@Inject` (not constructor injection). This is the established pattern throughout the codebase.

### Checkstyle Rules (enforced on all modules including tests)

- No tab characters; use 4-space indentation.
- No trailing whitespace; newline required at end of file.
- No `@author` Javadoc tags.
- No star imports (except static member imports).
- No JUnit 4 imports (`junit.framework.*`, `org.junit.Test`, etc.); use JUnit 5 (`org.junit.jupiter`).
- Import order: all other packages first, then `javax`, then `java`, then static imports in a separate group at the bottom, sorted alphabetically.
- Braces required on all control structures; opening brace on same line (K&R style).
- Generated sources under `target/generated-sources/` are excluded from checks.

### Naming Conventions

- Entity fields use Java camelCase; the `SnakeCasePhysicalNamingStrategy` in `common` translates to snake_case column names automatically. Do not use `@Column(name=...)` for simple name mapping.
- Flyway migrations follow `V1.{sequence}.0__{JIRA-KEY}_description.sql` in the `database` module.
- REST resource classes live under `routers/handlers/{domain}/` and are named `{Domain}Resource.java`.
- Repository classes live under `db/repositories/` and are named `{Entity}Repository.java`.
- DTOs live under `models/dto/v1/` (or `v2/`, `v3/` when versioned) and use MapStruct mappers.

### API Versioning Pattern

Public resources use inner static subclasses for versioning. The parent class holds the shared implementation; version-specific behavior overrides methods in the inner class. See `README.adoc` for the canonical example. Path constants are defined in `com.redhat.cloud.notifications.Constants`.

### Multi-Module Dependency Rules

- Shared libraries (`common`, `common-template`, `common-unleash`, `connector-common-v2`, `connector-common-authentication-v2`, `connector-common-http-v2`) produce JARs and must not depend on deployable modules.
- The `database` module contains only Flyway SQL migration files -- no Java code. Deterministic seed data belongs in Flyway SQL migrations, while runtime-dependent initialization belongs in Java code (see `docs/database-guidelines.md`).
- Only `backend` runs Flyway migrations in production (`quarkus.flyway.migrate-at-start=true`). The `engine` enables Flyway only for dev/test profiles.
- Connector modules follow a layered inheritance: `connector-common-v2` -> `connector-common-http-v2` -> specific connector. Authentication-requiring connectors also depend on `connector-common-authentication-v2`.

### Feature Toggles

Unleash is used for feature flags. It is disabled by default locally (`quarkus.unleash.active=false`) and activated in deployed environments. Feature toggle utilities are in the `common-unleash` module.

### Workspace Management

All endpoints (integrations) are associated with a workspace for RBAC tenant isolation. The workspace UUID is fetched from the RBAC service based on org_id.

**Workspace Entity**: Located in `common/src/main/java/com/redhat/cloud/notifications/models/Workspace.java`. Each workspace has a UUID (from RBAC) and an org_id. System workspaces (for platform integrations) have `org_id = NULL`.

**Endpoint-Workspace Relationship**: The `Endpoint` entity has a `@ManyToOne workspace` relationship. New endpoints are automatically assigned a workspace during creation via `WorkspaceRepository.createOrGetDefaultWorkspace(orgId)`. The `workspace_id` column in the `endpoints` table is indexed for query performance.

**Workspace Lookup Convention**: `WorkspaceRepository.createOrGetDefaultWorkspace(orgId)` is the canonical method for assigning a workspace to an endpoint. It checks the local DB first via `findWorkspaceByOrgId()` before calling the external RBAC service (via `WorkspaceUtils.getDefaultWorkspaceId(orgId)`), and creates a workspace record if none exists. New code that needs a workspace should use this method rather than calling `WorkspaceUtils.getDefaultWorkspaceId()` directly, to avoid unnecessary RBAC calls.

**Bootstrap Process**: For endpoints without workspace assignments, use the internal admin endpoint:
```bash
POST /internal/notifications/v1/backend/workspace/bootstrap
```

This one-time operation:
1. Creates or finds the system workspace (org_id = NULL) and assigns it to system endpoints
2. For each org with endpoints: fetches workspace UUID from RBAC, creates workspace record, assigns to org's endpoints
3. Is idempotent - safe to run multiple times

**Legacy Organizations and RBAC Edge Cases**:

RBAC workspace lookup has known edge cases where it returns null for legacy organizations that predate workspace support (observed particularly on stage).
- `WorkspaceUtils.getDefaultWorkspaceId()` returns `null` when RBAC returns no workspace or an empty workspace ID, allowing callers to decide how to handle missing workspace data.
- During bootstrap, `WorkspaceBootstrapResource` handles this by logging a warning and skipping the organization (recording the failure in the summary errors map) rather than treating it as a fatal error.
- Defensive null-checks on workspace IDs returned from RBAC are intentional and guard against known production edge cases; they must not be flagged or removed as dead code.

**Testing Without RBAC** (local development/testing):

When `rbac.workspace-lookup.enabled=false` (default for tests), `WorkspaceUtils.getDefaultWorkspaceId()` returns deterministic UUIDs without calling the RBAC service:
```bash
# In application.properties or test configuration
rbac.workspace-lookup.enabled=false
```

This generates workspace UUIDs using `UUID.nameUUIDFromBytes("workspace-for-" + orgId)`, providing consistent test data without external dependencies. This setting only affects workspace lookups and does not impact other RBAC functionality.

**Test Workspace Stubs**:

Because endpoint creation now auto-populates the workspace (calling `WorkspaceUtils.getDefaultWorkspaceId` under the hood), test classes that create endpoints must add a catch-all Mockito stub:
```java
when(workspaceUtils.getDefaultWorkspaceId(anyString()))
    .thenAnswer(invocation -> KesselTestHelper.getDeterministicWorkspaceId(invocation.getArgument(0)));
```

Place this before any org-specific stubs in `@BeforeEach`. See `KesselTestHelper.getDeterministicWorkspaceId` for the deterministic UUID derivation.

**WorkspaceRepository**: Located in `backend/src/main/java/com/redhat/cloud/notifications/db/repositories/WorkspaceRepository.java`. Provides methods for:
- `createOrGetDefaultWorkspace(String)` - Canonical workspace lookup/assignment: checks local DB first (`findWorkspaceByOrgId`), queries RBAC only if no local record exists, and creates/returns the workspace
- `findWorkspaceByOrgId(String)` - Checks local DB for an existing org workspace record
- `createOrGetWorkspace(UUID, String)` - Idempotent workspace creation for org workspaces
- `getSystemWorkspace()` - Fetches system workspace (created by migration V1.143.0)
- `getOrgIdsNeedingWorkspaceAssignment()` - Returns orgs with unassigned endpoints
- `assignWorkspaceToEndpoints(UUID, String)` - Bulk endpoint assignment (updates ALL endpoints for org)
- `assignSystemWorkspace(UUID)` - Assigns system workspace to system endpoints

### Connector Payload Structures

Connectors receive CloudEvent payloads with different JSON structures. When adding cross-connector functionality that accesses event data, verify the correct key for each connector type:

| Connector Type | Wrapper Key | Model Class | Notes |
|---|---|---|---|
| Camel-based (Google Chat, Slack, Teams) | `eventData` | `CamelNotification` (no `@JsonProperty`) | Default Java field name |
| Email | `event_data` | `EmailNotification` with `@JsonProperty("event_data")` | Snake_case in JSON |
| Drawer | `event_data` | `DrawerNotificationToConnector` with `@JsonProperty("event_data")` | Nested: `event_data.data` contains tags |
| Webhook, PagerDuty | `payload` | `NotificationToConnectorHttp` / `PagerDutyNotification` (`@JsonProperty("payload")`) | Direct `JsonObject` access; different wrapper key entirely |
| ServiceNow | `notif-metadata` | `ServiceNowNotification` | Processed by `EventingProcessor`; metadata in `notif-metadata`, event data at root |
| Splunk | `notif-metadata`, `events` | `SplunkNotification` | Processed by `EventingProcessor`; `events` array and `notif-metadata` |

Always check the `@JsonProperty` annotations on the model class to determine the correct JSON key. Do not assume all connectors follow the same pattern.

### Notification Event Processing Pipeline

Events flow through a multi-module pipeline from ingestion in `engine` to recipient resolution and connector delivery. When modifying recipient handling or introducing new recipient sources or fields, trace the data flow through all pipeline stages and ensure these invariants are preserved:

1. **Event Ingestion (`engine`)**:
   - Ingress actions arrive as Kafka CloudEvents and are ingested by `engine`.
   - Events are routed to endpoint-specific processors (`EmailProcessor`, `DrawerProcessor`, `WebhookTypeProcessor`, etc.).

2. **Subscription Filtering (`engine`)**:
   - `EmailProcessor` and `DrawerProcessor` check subscription preferences for the organization.
   - In `EmailProcessor`, recipient blocks may be removed (`recipientSettings.removeIf(...)` logic) when:
     - The event type is not subscribed by default,
     - User preferences are not ignored (`ignoreUserPreferences` is false), and
     - There are no subscribers to the event type.
   - **Critical Invariant**: This filter must explicitly account for any non-org-user recipient fields (such as internal usernames or internal emails). Blocks targeting internal or direct recipients must not be removed simply because no org user has subscribed, otherwise internal-only or direct recipient blocks are silently dropped.
   - If all recipient settings are removed, processing stops early and no notification is sent.

3. **Digest Aggregation (`engine`)**:
   - `EmailAggregator` aggregates events for daily or weekly digest delivery rather than sending instant notifications.
   - **Critical Invariant**: Only org-scoped recipients should be included in digest aggregation. Recipients requiring external resolution (such as internal IT users resolved via IT lookups) must be excluded from aggregation payloads (e.g., via `ActionRecipientSettings`). Including them causes pointless external lookups on every aggregation cycle for recipients who never receive digests.

4. **Recipient Resolution (`recipients-resolver`)**:
   - `RecipientsResolver` resolves target recipients: org users (via RBAC / Kessel) and internal users (via external IT service). Direct emails bypass resolution and are handled directly in connectors.
   - **Failure Isolation**: Auxiliary lookups to external services (like the IT service) can time out or throw exceptions. An unhandled failure in an auxiliary resolution path must not abort the entire request and kill notifications for valid org users. Fallback and failure isolation behavior across resolution paths must be designed explicitly.
   - **Internal-Only Guard & Whole-Org Fallback**: In `RecipientsResolver`, an empty user list normally falls back to notifying the entire org. Recipient blocks targeting only internal recipients (no org users or groups specified) must never trigger this whole-org fallback. The internal-only guard (`isInternalOnlyRequest`) checks `internalUsernames` (not emails) because internal emails do not flow through `RecipientsResolver` — they are carried in the recipient settings payload directly to the email connector, where internal-email-only blocks are filtered before calling the resolver (`isInternalEmailOnlyBlock`). Both guards prevent inadvertently broadcasting messages meant for specific individuals to an entire organization.

5. **Connector Delivery (`connector-email` / other connectors)**:
   - Connectors (e.g. `connector-email`) receive CloudEvents from `engine` and perform final delivery (e.g., sending emails via BOP).
   - **Email Normalization & Deduplication**: Email addresses originate from multiple sources (resolved org users, internal users, direct emails). All email addresses must be normalized (trimmed and lowercased) before deduplication. If email addresses are not lowercased before deduplication, the same recipient can receive duplicate emails.
   - Instant notifications partition recipients by locale for localized rendering, ensuring each recipient is sent only one notification across locale groups.

6. **Cross-Cutting Recipient Checklist**:
   When adding a new recipient source, type, or field, trace its path through **ALL** pipeline stages:
   - **Filtering**: Does the subscription gate in `engine` (`EmailProcessor`/`DrawerProcessor`) account for the new field, or will it silently drop blocks when no org user has subscribed?
   - **Aggregation**: Is the recipient excluded from daily/weekly digest aggregation (`EmailAggregator`) if it is not an org-scoped subscriber?
   - **Resolution**: Can an external service failure or timeout during lookup block other recipients?
   - **Fallbacks**: Does a block targeting only this recipient type guard against falling through to whole-org notification fallbacks in `RecipientsResolver` (e.g., via `isInternalOnlyRequest` in `RecipientsResolver` for internal usernames, or by filtering internal-email-only blocks before resolution in the connector)?
   - **Delivery**: Are email addresses trimmed and converted to lower case before deduplication in the connector?

### Admin-Console (Yarn / Node.js)

The `admin-console/src/main/webapp/` directory is a Yarn 4 (Berry) project using corepack.

- **Never manually edit `yarn.lock`.** It is a generated file. After modifying `package.json` (dependencies, resolutions, etc.), regenerate it:
  ```sh
  cd admin-console/src/main/webapp
  corepack yarn install
  ```
- CI runs `corepack yarn install`, which Yarn Berry treats as an immutable install when the `CI` environment variable is set (as in GitHub Actions). Manual edits will fail.
- After any change to `admin-console/` files, verify the build:
  ```sh
  ./mvnw clean verify -Padmin-console -pl :checkstyle,:notifications-admin-console --no-transfer-progress
  ```
- The `resolutions` field in `package.json` overrides transitive dependency versions. When bumping a resolution, run `yarn install` to let Yarn resolve the correct version and compute checksums.

## Detailed Guidelines

For domain-specific conventions, refer to these guideline documents:

1. [Code Organization](docs/code-organization-guidelines.md) -- Module architecture, packages, Flyway, import order
2. [API Contracts](docs/api-contracts-guidelines.md) -- REST conventions, versioning, DTOs, pagination, OpenAPI
3. [Database](docs/database-guidelines.md) -- Schema, Flyway, data initialization placement, entity conventions, repository patterns
4. [Data Validation](docs/data-validation-guidelines.md) -- Bean Validation, DTOs, MapStruct, JSON serialization
5. [Security](docs/security-guidelines.md) -- ConsoleAuthMechanism, @Authorization, RBAC/Kessel
6. [Testing](docs/testing-guidelines.md) -- @QuarkusTest, DbIsolatedTest, WireMock, connector tests
7. [Async and Messaging](docs/async-and-messaging-guidelines.md) -- Kafka, connector frameworks, CloudEvents
8. [Configuration](docs/configuration-guidelines.md) -- Config classes, property naming, Unleash, secrets
9. [Error Handling](docs/error-handling-guidelines.md) -- JAX-RS mappers, connector retry, DelayedThrower
10. [Integration](docs/integration-guidelines.md) -- v2 connector components, REST clients, Sources auth, payload structures
11. [Logging and Observability](docs/logging-and-observability-guidelines.md) -- Logging, Micrometer metrics, health checks
12. [Performance](docs/performance-guidelines.md) -- @Blocking, backpressure, caches, deduplication
13. [Dependency Management](docs/dependency-management-guidelines.md) -- Maven BOMs, inter-module deps, Renovate
14. [Deployment](docs/deployment-guidelines.md) -- Dockerfiles, Tekton/Konflux, Clowder, GitHub Actions
15. [Templates](docs/template-guidelines.md) -- Qute template organization, registration, rendering, extensions, testing

## CI/CD

- **GitHub Actions**: `build.yml` runs `./mvnw clean verify` on every push/PR. It also builds the admin-console when `admin-console/` files change and uploads OpenAPI spec artifacts.
- **Tekton/Konflux**: `.tekton/` contains per-module PipelineRun definitions for pull-request and push events against `master`. These build container images using the Dockerfiles in `docker/`.
- **Renovate (MintMaker)**: Configured via `renovate.jsonc` for Maven, npm, GitHub Actions, Dockerfile and Tekton pipeline reference updates, with automerge for low-risk updates.
- **FullSend Infrastructure**: The `.github/workflows/fullsend*` files (`.yml` and `.yaml`) are managed upstream by FullSend. GitHub Actions and dependencies used exclusively in these workflows (e.g., `fullsend-ai/fullsend`) are fullsend infrastructure dependencies — do not add them to the Renovate automerge whitelist in `renovate.jsonc` or propose changes to their management. Their updates are handled upstream.
- **CodeQL**: Security scanning runs via `.github/workflows/codeql-analysis.yml`.

## Template Internationalization (i18n)

Email templates support locale-aware rendering via Quarkus Qute message bundles. Follow these rules whenever adding or modifying email templates:

### Message Bundle Conventions

- Each application that needs translated strings must have its own `@MessageBundle` interface in `common-template/src/main/java/.../qute/templates/i18n/`, named after the application (e.g., `IntegrationsMessages` with `@MessageBundle("integrations")`).
- Shared email layout strings (button labels, footer text) belong to the `EmailLayoutMessages` interface (`@MessageBundle("layout")`), **not** to application-specific bundles.
- Do not mix layout strings with event-type-specific strings in the same bundle.

### Properties Files

- **Always create the default English properties file** (`{bundleName}.properties`) alongside any new `@MessageBundle` interface. This is mandatory even if no translations are planned yet -- the file is the source of truth for all message keys.
- Place properties files in `common-template/src/main/resources/messages/`.
- File naming: `{bundleName}.properties` (English default), `{bundleName}_fr.properties` (French), etc.
- The bundle name in the annotation must match the file prefix exactly.

### Content Rules

- Do **not** embed HTML markup (`<a>`, `<b>`, etc.) in message strings. Keep `<a>` tags in the `.html` template; only put text content in messages.
- Product names with capital letters (e.g., "Integrations", "Console") must **not** be translated -- keep them in English in all locale files.
- Common nouns (e.g., "integration" as a concept) may be translated.

### Template Namespace

- Reference messages in templates using the bundle name as namespace: `{integrations:messageKey}` or `{layout:messageKey}`.
- If a `{#let}` block needs to resolve a variable before using it in a second `{#let}`, nest the two blocks rather than combining them on one line (Qute evaluates assignments left-to-right within a single `{#let}`).

### Template Gotchas

- **`.or()` only handles missing properties, not empty strings.** The Qute `.or(fallback)` method activates only when the preceding expression resolves to `Results.NotFound` (the property is absent or undefined). If the property is present but set to an empty string `""`, `.or()` will not trigger — the empty string is used as-is. When a context property may be present but empty, use `{#if}` / `{#else}` instead:
  ```html
  {#if action.context.customer_name}
      <strong>{action.context.customer_name}</strong>
  {#else}
      <strong>{action.context.customer_id}</strong>
  {/if}
  ```
- **`.or()` is appropriate when a property is guaranteed non-empty or truly optional.** Event context properties documented as mandatory in the notification pipeline can safely use `.or()` as a defensive fallback because they are never empty — only absent in error scenarios. See `docs/template-guidelines.md` for details.

## Key Gotchas

- The `database` module has no Java code -- it exists solely to hold Flyway migration SQL files that are picked up by other modules at build time via classpath. Deterministic seed data and related bulk updates belong in Flyway SQL migrations, while runtime-dependent data initialization (e.g., external service calls) belongs in Java code. See `docs/database-guidelines.md` for details.
- Connectors are independent deployable services, not libraries. Each has its own `application.properties`, Dockerfile, and Tekton pipeline.
- The Clowder Config Source translates OpenShift Clowder environment configuration into Quarkus properties. Locally, fallback defaults in `application.properties` use `${clowder.endpoints...url:http://localhost:...}` syntax.
- Clowder Config Source can throw exceptions (not return null) for incomplete V2 endpoint entries. Property expression defaults (`${...:fallback}`) do not apply to exceptions — use programmatic lookup with try/catch instead. See `docs/configuration-guidelines.md` for details.
- OpenAPI specs are generated per API version during the build and uploaded as CI artifacts. They are filtered by the `OApiFilter` class.
- The `admin-console` module is behind the `admin-console` Maven profile and is not built by default.
- Backend runs on port 8085, engine on 8087 (tests use 9085/9087 respectively) to avoid conflicts when running locally.
