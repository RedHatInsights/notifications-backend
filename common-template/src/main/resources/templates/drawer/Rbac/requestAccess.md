{#include drawer/Common/commonDrawerNotification.md}
{#body}
{#let userLink=rbacLink:userMd(data.events[0].payload.username, environment.url, query_params)}
{#let urlLink=rbacLink:linkMd(data.events[0].payload.url_path, data.events[0].payload.url_path, query_params)}
{rbac:requestAccessDrawerBody(userLink, urlLink)}
{/let}
{/let}
{/body}
{/include}
