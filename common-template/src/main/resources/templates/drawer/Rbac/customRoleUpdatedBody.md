{#include drawer/Common/commonDrawerNotification.md}
{#body}
{#let userLink=rbacLink:userMd(data.events[0].payload.username, environment.url, query_params)}
{#let roleLink=rbacLink:roleMd(data.events[0].payload.name, data.events[0].payload.uuid, environment.url, query_params)}
{rbac:customRoleUpdatedBody(userLink, roleLink)}
{/let}
{/let}
{/body}
{/include}
