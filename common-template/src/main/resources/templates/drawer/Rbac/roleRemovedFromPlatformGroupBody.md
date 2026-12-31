{#include drawer/Common/commonDrawerNotification.md}
{#body}
{#let roleLink=rbacLink:roleMd(data.events[0].payload.role.name, data.events[0].payload.role.uuid, environment.url, query_params)}
{rbac:roleRemovedFromPlatformGroupBody(roleLink)}
{/let}
{/body}
{/include}
