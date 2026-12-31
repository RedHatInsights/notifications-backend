{#include drawer/Common/commonDrawerNotification.md}
{#body}
{#let userLink=rbacLink:userMd(data.events[0].payload.username, environment.url, query_params)}
{#let roleLink=rbacLink:roleMd(data.events[0].payload.role.name, data.events[0].payload.role.uuid, environment.url, query_params)}
{#if data.events[0].payload.operation == "added"}{rbac:customPlatformGroupUpdatedBodyAdded(userLink, roleLink)}{#else}{rbac:customPlatformGroupUpdatedBodyRemoved(userLink, roleLink)}{/if}
{/let}
{/let}
{/body}
{/include}
