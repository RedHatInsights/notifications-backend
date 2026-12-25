{#include drawer/Common/commonDrawerNotification.md}
{#body}
{#let label=rbac:tamAccessRequestLinkLabel}
{#let accessRequestsLink=rbacLink:accessRequestsLinkMd(label, environment.url, query_params)}
{rbac:tamAccessRequestBody} {rbac:tamAccessRequestReview(accessRequestsLink)}
{/let}
{/let}
{/body}
{/include}
