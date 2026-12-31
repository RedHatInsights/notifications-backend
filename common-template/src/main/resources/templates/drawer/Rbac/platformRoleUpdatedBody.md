{#include drawer/Common/commonDrawerNotification.md}
{#body}
{#let roleLink=rbacLink:roleMd(data.events[0].payload.name, data.events[0].payload.uuid, environment.url, query_params)}
{rbac:platformRoleUpdatedBody(roleLink)}
{/let}
{/body}
{/include}
