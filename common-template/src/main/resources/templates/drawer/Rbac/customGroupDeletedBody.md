{#include drawer/Common/commonDrawerNotification.md}
{#body}
{#let userLink=rbacLink:userMd(data.events[0].payload.username, environment.url, query_params)}
{#let groupName=rbacLink:boldMd(data.events[0].payload.name)}
{rbac:groupDeletedBody(userLink, groupName)}
{/let}
{/let}
{/body}
{/include}
