{#include drawer/Common/commonDrawerNotification.md}
{#body}
{#let userLink=rbacLink:userMd(data.events[0].payload.username, environment.url, query_params)}
{#let roleName=rbacLink:boldMd(data.events[0].payload.name)}
{rbac:customRoleDeletedBody(userLink, roleName)}
{/let}
{/let}
{/body}
{/include}
